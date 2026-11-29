# TeamPulse — networking architecture (AWS)

![TeamPulse AWS networking](diagrams/network-architecture.png)

Editable source: [diagrams/network-architecture.drawio](diagrams/network-architecture.drawio). Open it at
[app.diagrams.net](https://app.diagrams.net) (*File → Open from → Device*) or in the draw.io desktop or VS Code
extension. Everything below comes from `deployment/aws/modules/{network,edge,ecs-service,rds}` and
`deployment/aws/stacks/teampulse`.

## 1. The path of a request

1. **Route 53** resolves the domain to **CloudFront**. TLS 1.2+, HSTS and a strict CSP are set at the edge. **AWS WAF**
   applies the managed rule sets and rate limits.
2. CloudFront serves `/` from the **private S3 bucket** of the SPA through Origin Access Control. The bucket has no
   public access.
3. `/bff/*`, `/api/*`, `/auth/*` and `/.well-known/*` go to the **ALB** over HTTPS with a **secret origin header**. The
   ALB's security group accepts 443 only from the CloudFront managed prefix list, and its listener rejects requests
   without the header, so the ALB cannot be reached around CloudFront.
4. The ALB forwards `/bff/*` and `/api/*` to **web-bff**, and `/auth/*` and `/.well-known/*` to **identity-service**.
   Both listen on 8080 in the private app subnets.
5. web-bff calls the owning service on 8080 through **ECS Service Connect** with the user's JWT.
6. Services reach **RDS PostgreSQL** on 5432 in the data subnets, with TLS required (`sslmode=verify-full`).

## 2. VPC layout

One VPC per environment, three subnet tiers in every Availability Zone, each subnet a /20:

| Tier | Contents | dev (10.40.0.0/16, 2 AZs) | staging 10.41/16 · prod 10.42/16 (3 AZs) |
|---|---|---|---|
| **Public** | ALB nodes, NAT gateways | 10.40.0.0/20 · 10.40.16.0/20 | x.x.0.0/20 · x.x.16.0/20 · x.x.32.0/20 |
| **App** (private) | ECS Fargate tasks: 7 services, migration and db-bootstrap tasks | 10.40.64.0/20 · 10.40.80.0/20 | x.x.64.0/20 · x.x.80.0/20 · x.x.96.0/20 |
| **Data** (private) | RDS primary and Multi-AZ standby | 10.40.128.0/20 · 10.40.144.0/20 | x.x.128.0/20 · x.x.144.0/20 · x.x.160.0/20 |

| | dev | staging / prod |
|---|---|---|
| NAT gateways | 1, in AZ a | one per AZ |
| Interface VPC endpoints | none: AWS APIs go through NAT, to save cost | 13: `ecr.api`, `ecr.dkr`, `logs`, `secretsmanager`, `sqs`, `events`, `email`, `sts`, `kms`, `ssm`, `monitoring`, `xray`, `scheduler` |
| Gateway VPC endpoints | S3, DynamoDB | S3, DynamoDB |
| RDS | single-AZ | Multi-AZ (synchronous standby) |

## 3. Network ACLs (stateless, per tier)

| Tier | Inbound | Outbound |
|---|---|---|
| Public | 443 from anywhere · ephemeral 1024–65535 (return traffic) | all |
| App | all from inside the VPC · ephemeral 1024–65535 from anywhere (NAT and endpoint replies) | all |
| Data | 5432 from each **app** subnet only | ephemeral 1024–65535 to the VPC |

## 4. Security groups (stateful, per component)

| Security group | Accepts | From |
|---|---|---|
| ALB | 443 | CloudFront managed prefix list only |
| web-bff, identity-service | 8080 | ALB |
| every service except web-bff | 8080 | web-bff |
| identity-service | 8080 | event-tracking, insight, habit, challenge, notification (JWKS, client-credentials tokens, internal API) |
| habit-service | 8080 | event-tracking (projection miss) |
| event-tracking-service | 8080 | insight (reconciliation reports) |
| RDS | 5432 | each service that owns a database, and the db-bootstrap task |
| db-bootstrap task | — | egress only: 5432 to RDS, 443 for the image and logs |

Nothing else is open. Services' outbound traffic goes to AWS APIs (through endpoints, or NAT in dev) and to each other.

## 5. What runs outside the VPC

| Component | How it is reached and protected |
|---|---|
| CloudFront, WAF, S3 (SPA) | Global edge; the bucket is private behind Origin Access Control |
| **Lambda ×4** | Run in the AWS-managed network (no VPC needed: they touch only SQS, DynamoDB and EventBridge). Triggered by their SQS queues; IAM limits each to its own table and queue |
| EventBridge, SQS, DynamoDB, Secrets Manager, KMS, ECR, CloudWatch, SES | Regional AWS APIs. From the VPC through VPC endpoints (staging/prod) or NAT (dev); every call is signed with the task's IAM role (least privilege per service) |

## 6. Encryption

- **In transit:** HTTPS at CloudFront and the ALB; TLS to RDS (`rds.force_ssl`); AWS APIs over HTTPS.
- **At rest:** one KMS key per environment encrypts RDS, DynamoDB, SQS, EventBridge archive, CloudWatch Logs and
  Secrets Manager.

## 7. Local equivalent

`deployment/local` mirrors the request path on one machine. An nginx gateway on `http://localhost:5173` plays
CloudFront + ALB, with the same routes and the same CSP. All containers share one Docker network. See
[local-deployment.md](local-deployment.md).
