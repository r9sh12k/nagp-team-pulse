# Network baseline (Backend.md §9.1, P0.4): one VPC with three subnet tiers per AZ — public (ALB, NAT),
# app (ECS tasks) and data (RDS) — NACLs per tier, interface endpoints for AWS APIs and gateway
# endpoints for S3/DynamoDB so service traffic to AWS stays private. NAT only for outbound calls to
# the internet such as webhooks (single NAT in dev to save cost, Backend.md §16).

locals {
  azs       = slice(data.aws_availability_zones.available.names, 0, var.az_count)
  tiers     = { public = 0, app = 1, data = 2 }
  nat_count = var.single_nat_gateway ? 1 : var.az_count
  interface_endpoints = toset([
    "ecr.api", "ecr.dkr", "logs", "secretsmanager", "sqs", "events", "email", "sts", "kms", "ssm",
    "monitoring", "xray", "scheduler",
  ])
}

data "aws_availability_zones" "available" {
  state = "available"
}

data "aws_region" "current" {}

resource "aws_vpc" "this" {
  cidr_block           = var.cidr_block
  enable_dns_hostnames = true
  enable_dns_support   = true
  tags                 = merge(var.tags, { Name = "${var.name}-vpc" })
}

resource "aws_subnet" "tier" {
  for_each = {
    for pair in setproduct(keys(local.tiers), range(var.az_count)) :
    "${pair[0]}-${pair[1]}" => { tier = pair[0], az_index = pair[1] }
  }

  vpc_id                  = aws_vpc.this.id
  availability_zone       = local.azs[each.value.az_index]
  cidr_block              = cidrsubnet(var.cidr_block, 4, local.tiers[each.value.tier] * 4 + each.value.az_index)
  map_public_ip_on_launch = false # nothing gets a public IP implicitly, not even in public subnets
  tags = merge(var.tags, {
    Name = "${var.name}-${each.key}"
    Tier = each.value.tier
  })
}

# --- Internet egress ------------------------------------------------------------------------------

resource "aws_internet_gateway" "this" {
  vpc_id = aws_vpc.this.id
  tags   = merge(var.tags, { Name = "${var.name}-igw" })
}

resource "aws_eip" "nat" {
  count  = local.nat_count
  domain = "vpc"
  tags   = merge(var.tags, { Name = "${var.name}-nat-${count.index}" })
}

resource "aws_nat_gateway" "this" {
  count         = local.nat_count
  allocation_id = aws_eip.nat[count.index].id
  subnet_id     = aws_subnet.tier["public-${count.index}"].id
  tags          = merge(var.tags, { Name = "${var.name}-nat-${count.index}" })
}

resource "aws_route_table" "public" {
  vpc_id = aws_vpc.this.id
  route {
    cidr_block = "0.0.0.0/0"
    gateway_id = aws_internet_gateway.this.id
  }
  tags = merge(var.tags, { Name = "${var.name}-public" })
}

resource "aws_route_table" "app" {
  count  = var.az_count
  vpc_id = aws_vpc.this.id
  route {
    cidr_block     = "0.0.0.0/0"
    nat_gateway_id = aws_nat_gateway.this[var.single_nat_gateway ? 0 : count.index].id
  }
  tags = merge(var.tags, { Name = "${var.name}-app-${count.index}" })
}

# The data tier has no route to the internet at all.
resource "aws_route_table" "data" {
  vpc_id = aws_vpc.this.id
  tags   = merge(var.tags, { Name = "${var.name}-data" })
}

resource "aws_route_table_association" "public" {
  count          = var.az_count
  subnet_id      = aws_subnet.tier["public-${count.index}"].id
  route_table_id = aws_route_table.public.id
}

resource "aws_route_table_association" "app" {
  count          = var.az_count
  subnet_id      = aws_subnet.tier["app-${count.index}"].id
  route_table_id = aws_route_table.app[count.index].id
}

resource "aws_route_table_association" "data" {
  count          = var.az_count
  subnet_id      = aws_subnet.tier["data-${count.index}"].id
  route_table_id = aws_route_table.data.id
}

# --- NACLs per tier (defence in depth on top of security groups) ---------------------------------

resource "aws_network_acl" "public" {
  vpc_id     = aws_vpc.this.id
  subnet_ids = [for i in range(var.az_count) : aws_subnet.tier["public-${i}"].id]

  ingress { # HTTPS from CloudFront (the ALB security group narrows this to the CloudFront prefix list)
    rule_no    = 100
    protocol   = "tcp"
    action     = "allow"
    cidr_block = "0.0.0.0/0"
    from_port  = 443
    to_port    = 443
  }
  ingress { # return traffic for NAT and ALB
    rule_no    = 200
    protocol   = "tcp"
    action     = "allow"
    cidr_block = "0.0.0.0/0"
    from_port  = 1024
    to_port    = 65535
  }
  egress {
    rule_no    = 100
    protocol   = "-1"
    action     = "allow"
    cidr_block = "0.0.0.0/0"
    from_port  = 0
    to_port    = 0
  }
  tags = merge(var.tags, { Name = "${var.name}-public" })
}

resource "aws_network_acl" "app" {
  vpc_id     = aws_vpc.this.id
  subnet_ids = [for i in range(var.az_count) : aws_subnet.tier["app-${i}"].id]

  ingress {
    rule_no    = 100
    protocol   = "tcp"
    action     = "allow"
    cidr_block = var.cidr_block
    from_port  = 0
    to_port    = 65535
  }
  ingress { # return traffic from NAT (webhooks, public AWS APIs)
    rule_no    = 200
    protocol   = "tcp"
    action     = "allow"
    cidr_block = "0.0.0.0/0"
    from_port  = 1024
    to_port    = 65535
  }
  egress {
    rule_no    = 100
    protocol   = "-1"
    action     = "allow"
    cidr_block = "0.0.0.0/0"
    from_port  = 0
    to_port    = 0
  }
  tags = merge(var.tags, { Name = "${var.name}-app" })
}

resource "aws_network_acl" "data" {
  vpc_id     = aws_vpc.this.id
  subnet_ids = [for i in range(var.az_count) : aws_subnet.tier["data-${i}"].id]

  dynamic "ingress" { # PostgreSQL only from the app tier
    for_each = range(var.az_count)
    content {
      rule_no    = 100 + ingress.value
      protocol   = "tcp"
      action     = "allow"
      cidr_block = aws_subnet.tier["app-${ingress.value}"].cidr_block
      from_port  = 5432
      to_port    = 5432
    }
  }
  egress { # responses back to the VPC only
    rule_no    = 100
    protocol   = "tcp"
    action     = "allow"
    cidr_block = var.cidr_block
    from_port  = 1024
    to_port    = 65535
  }
  tags = merge(var.tags, { Name = "${var.name}-data" })
}

# --- VPC endpoints -------------------------------------------------------------------------------

resource "aws_security_group" "endpoints" {
  name_prefix = "${var.name}-endpoints-"
  description = "HTTPS from the VPC to interface endpoints"
  vpc_id      = aws_vpc.this.id

  ingress {
    description = "HTTPS from inside the VPC"
    from_port   = 443
    to_port     = 443
    protocol    = "tcp"
    cidr_blocks = [var.cidr_block]
  }
  tags = var.tags

  lifecycle {
    create_before_destroy = true
  }
}

resource "aws_vpc_endpoint" "interface" {
  for_each            = var.enable_interface_endpoints ? local.interface_endpoints : toset([])
  vpc_id              = aws_vpc.this.id
  service_name        = "com.amazonaws.${data.aws_region.current.region}.${each.key}"
  vpc_endpoint_type   = "Interface"
  private_dns_enabled = true
  subnet_ids          = [for i in range(var.az_count) : aws_subnet.tier["app-${i}"].id]
  security_group_ids  = [aws_security_group.endpoints.id]
  tags                = merge(var.tags, { Name = "${var.name}-${each.key}" })
}

resource "aws_vpc_endpoint" "gateway" {
  for_each          = toset(["s3", "dynamodb"])
  vpc_id            = aws_vpc.this.id
  service_name      = "com.amazonaws.${data.aws_region.current.region}.${each.key}"
  vpc_endpoint_type = "Gateway"
  route_table_ids   = aws_route_table.app[*].id
  tags              = merge(var.tags, { Name = "${var.name}-${each.key}" })
}
