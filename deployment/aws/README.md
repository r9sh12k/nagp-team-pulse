# deployment/aws

Infrastructure as code for TeamPulse on AWS (Terraform ≥ 1.10, AWS provider 6.x; ADR-028).
Step-by-step deployment guide: [docs/aws-deployment.md](../../docs/aws-deployment.md).

## Layout

```
bootstrap/               one-time account setup: state buckets, ECR, Lambda artifact bucket, GitHub OIDC roles
events/routing.yaml      single source of truth for event routing (also read by the local router)
modules/
  network                VPC, public/app/data subnets × AZs, NACLs per tier, NAT, VPC endpoints
  edge                   S3 (OAC) + CloudFront + WAF + security headers, ALB accepting CloudFront only
  ecs-cluster            Fargate cluster, Container Insights, Service Connect namespace
  ecs-service            one service: SG, task/execution roles, ADOT sidecar, Service Connect,
                         optional ALB route, autoscaling, migration task definition, alarms
  rds                    PostgreSQL 18 Multi-AZ, TLS enforced, PITR, cross-region backups,
                         rendered per-service DB bootstrap SQL
  dynamodb               one table per bounded context (on-demand, PITR, KMS, TTL)
  eventing               bus + archive, SQS queue + DLQ + rule per consumer, Scheduler ticks, alarms
  lambda                 Java 25 + SnapStart, live alias, SQS event source mapping, alarms
  observability          SNS topics, platform alarms, event-pipeline dashboard, budget
  ses                    sending domain (DKIM/SPF/DMARC), configuration set, bounce feedback queue
stacks/teampulse         composes everything for one environment
envs/{dev,staging,prod}  environment roots (S3 backend with native locking, providers, sizes)
```

## Usage

Full guide: [docs/aws-deployment.md](../../docs/aws-deployment.md). In short:

```bash
cd bootstrap && terraform init && terraform apply -var github_repository=<owner>/<repo>   # once per account
# fill envs/<env>/terraform.tfvars, push to main (ci.yml publishes images + Lambda jars), then
# Actions → release → <env>: secrets → db-bootstrap → migrations → apply → Lambda aliases → SPA
```

`terraform.tfvars` holds placeholder account values (zone, certificates, registry) to replace per account. Secret
**values** are never in Terraform or its state. The stack creates empty Secrets Manager secrets, and
`scripts/init-secrets.sh` fills the empty ones once: origin header, signing keys, client secrets, DB passwords,
HMAC key. The `db-bootstrap` ECS task (`stacks/teampulse/db_bootstrap.tf`) creates the databases and users inside
the VPC, and is safe to re-run.

CI runs `fmt -check`, `validate` on every root, tflint and checkov.
