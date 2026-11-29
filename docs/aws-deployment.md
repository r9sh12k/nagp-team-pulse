# Deploying TeamPulse to AWS

TeamPulse deploys to AWS with Terraform (`deployment/aws`) and two GitHub Actions workflows (`.github/workflows`).
The images and code are the same ones that run locally; only configuration and sizes differ.

> **Cost.** These steps create billable resources. A `dev` environment costs about **$290/month** (§8). Run
> `terraform destroy` when you no longer need it.

Repository: https://github.com/r9sh12k/nagp-team-pulse · Network design: [networking.md](networking.md)

## 0. How the code gets to ECS, Lambda and S3

TeamPulse is hybrid: request/response services run as containers on **ECS Fargate**, event-driven aggregation runs on
**Lambda**, and the web app is static files on **S3 + CloudFront**. Each kind is packaged differently, but all of them
come from the same commit and are deployed by the same release.

```mermaid
flowchart LR
  subgraph CI["ci.yml (every push to main)"]
    B[mvnw verify<br/>all tests] --> J1[7 service jars]
    B --> J2[4 Lambda jars]
  end
  J1 --> D1[docker build per service<br/>ARM64 · Trivy scan] --> ECR[(ECR<br/>teampulse/service:SHA<br/>immutable)]
  J2 --> S3A[(S3 artifacts<br/>lambdas/fn/SHA/fn-lambda.jar)]
  subgraph REL["release.yml (env + SHA, by hand / with approval)"]
    R1[resolve image digests<br/>+ Lambda jar keys] --> R2[db-bootstrap + migration<br/>ECS one-off tasks] --> R3[terraform apply]
    R3 --> ECS[ECS: new task definition<br/>image@sha256 digest → rolling deploy]
    R3 --> LV[Lambda: update code from S3<br/>publish version N]
    LV --> AL[alias live → N<br/>SQS trigger uses the alias]
    R3 --> SPA[npm run build → S3 sync<br/>CloudFront invalidation]
  end
  ECR --> R1
  S3A --> R1
```

| Target | Artifact | How it is deployed | Rollback |
|---|---|---|---|
| **ECS services** (7) | Docker image per service in ECR, tagged with the commit SHA (immutable) | The release pins each task definition to the image **digest** (`image@sha256:…`) and applies Terraform. ECS starts new tasks, waits for health checks, then drains the old ones; the deployment circuit breaker rolls back automatically on failure | Re-run the release with the previous SHA |
| **Migrations** | Same image as the service, `migrate` profile | One-off ECS task per service, run *before* the service rolls; Liquibase as the `*_migrator` user; changes are backward-compatible only | Forward fix (old code keeps working on the new schema) |
| **Lambdas** (4) | Fat jar per function in the S3 artifact bucket, `lambdas/<fn>/<sha>/<fn>-lambda.jar` | Terraform updates the function code from S3 and **publishes a new version**; SnapStart snapshots it. The release then moves the `live` alias, which the SQS event source mapping invokes, to that version | Point `live` back at the previous version (one CLI call) |
| **Web app** (SPA) | Static files built from `web/` | `aws s3 sync` to the SPA bucket: fingerprinted assets are cached for a year, `index.html` is never cached; then a CloudFront invalidation of `/index.html` | Re-run the release with the previous SHA |
| **Infrastructure** | Terraform in `deployment/aws` | `terraform apply` in the release (`fmt`, `validate`, tflint and checkov run on pull requests) | Revert the change and release again |

**Credentials.** Nothing is copied by hand and no AWS keys are stored in GitHub. The CI role can only push to ECR
and the artifact bucket, from `main`. Each environment's deploy role can only be assumed by that GitHub environment;
turn on *required reviewers* for the staging and prod environments in the repository settings.

## 1. What gets created

| Layer | Resources (per environment unless noted) |
|---|---|
| Account bootstrap (once) | S3 state bucket per environment · ECR repository per service · S3 Lambda-artifact bucket · GitHub OIDC provider and roles: CI, plan, deploy per environment |
| Network | VPC across 2–3 AZs with public / app / data subnets, NAT, NACLs per tier, VPC endpoints (gateway endpoints always; interface endpoints outside dev) |
| Edge | CloudFront + WAF (managed rules, rate limit) → S3 (SPA, OAC) and ALB (only from CloudFront, via a secret origin header) · Route 53 records |
| Compute | ECS Fargate cluster (ARM64, Container Insights, Service Connect) · 7 services with ADOT sidecars and autoscaling · a migration task per service · a `db-bootstrap` task · 4 Lambdas (Java 25, SnapStart, `live` alias, SQS event source) |
| Data | RDS PostgreSQL 18 (Multi-AZ in staging/prod, PITR, cross-region backup copies) with a database per service · DynamoDB `tp-streaks`, `tp-challenge`, `tp-insights` (on-demand, PITR) |
| Eventing | EventBridge bus + archive · SQS queue + DLQ per consumer · rules from `events/routing.yaml` · Scheduler ticks |
| Email | SES domain (DKIM, SPF, DMARC), configuration set, bounce queue |
| Operations | KMS key, Secrets Manager secrets, CloudWatch alarms → SNS, dashboard, AWS Budget |

## 2. Prerequisites

- An AWS account and an admin profile for the one-time bootstrap: `aws sts get-caller-identity` works.
- **Terraform ≥ 1.10** and **AWS CLI v2** (the steps run on Linux, macOS or WSL).
- A **domain** with a Route 53 hosted zone, for example `dev.teampulse.example.com`.
- **ACM certificates**: one in your region for the ALB origin name (`origin.<domain>`) and one in **us-east-1** for
  CloudFront (`<domain>`).
- This repository on **GitHub**, with environments `dev`, `staging` and `prod`. Add required reviewers on
  staging and prod.
- The default region is `ap-south-1`, with backup copies in `ap-south-2`. To change them, edit `region` /
  `backup_region` and each environment's `backend "s3"` block.

## 3. Step 1 — bootstrap the account (once)

```bash
cd deployment/aws/bootstrap
terraform init
terraform apply -var github_repository=<owner>/<repo>
terraform output github_variables
```

S3 bucket names are global. If `teampulse-terraform-state-<env>` is already taken, pass `-var name=<prefix>` and
use the same bucket name in `envs/<env>/main.tf` (`backend "s3"`). This root keeps its own state **locally** on
purpose, because it creates the state buckets. Keep `bootstrap/terraform.tfstate` safe; it is git-ignored.

Copy the outputs into GitHub (*Settings → Secrets and variables → Actions → Variables*):

| Variable | Where | Value |
|---|---|---|
| `AWS_REGION`, `AWS_CI_ROLE_ARN`, `AWS_PLAN_ROLE_ARN`, `ARTIFACT_BUCKET`, `ECR_REGISTRY` | Repository | from `github_variables` |
| `AWS_DEPLOY_ROLE_ARN` | **Each environment** (dev / staging / prod) | `github_variables.AWS_DEPLOY_ROLE_ARN[<env>]` |

No AWS keys are stored in GitHub. Each workflow assumes its role through OIDC:

- the **CI** role only from `main`;
- the **plan** role only from pull requests;
- each **deploy** role only from its own GitHub environment.

## 4. Step 2 — configure the environment

Edit `deployment/aws/envs/<env>/terraform.tfvars`. It holds no secrets:

| Setting | Example / source |
|---|---|
| `domain_name`, `hosted_zone_id` | your domain and its Route 53 zone |
| `alb_origin_domain`, `alb_certificate_arn` | `origin.<domain>` and its certificate (your region) |
| `cloudfront_certificate_arn` | certificate for `<domain>` in us-east-1 |
| `backup_replica_kms_key_arn` | KMS key in the backup region for RDS backup copies |
| `ecr_registry`, `artifact_bucket` | bootstrap outputs `ECR_REGISTRY`, `ARTIFACT_BUCKET` |
| `page_emails`, `budget_emails`, `dmarc_report_address` | who receives alarms, budget alerts and DMARC reports |
| `bootstrap_admin_email` | the **first org admin**, created once on first start |

Sizes per environment are in `envs/<env>/main.tf`:

| Setting | dev | staging / prod |
|---|---|---|
| `db_instance_class` | `db.t4g.medium` | larger |
| `db_multi_az` | `false` | `true` |
| `single_nat_gateway` | `true` | `false` |
| `min_tasks_cap` | `1` | higher |
| `max_tasks` | `4` | higher |
| `monthly_budget_usd` | `400` | higher |

## 5. Step 3 — publish a release set (CI)

Push to `main` (or merge a pull request). `ci.yml` then:

1. runs `./mvnw verify` (unit, ArchUnit and Testcontainers integration tests, coverage gate) and the web checks;
2. builds one **ARM64 image per service** tagged with the commit SHA, scans it with Trivy (fails on HIGH or
   CRITICAL), and pushes it to ECR (immutable tags);
3. uploads one **jar per Lambda** to `s3://<artifact-bucket>/lambdas/<function>/<sha>/<function>-lambda.jar`.

Pull requests run only the jobs their paths touch: `backend`, `web`, `infra` (fmt, validate, tflint, checkov)
or `local-stack`.

## 6. Step 4 — release to an environment

*Actions → release → Run workflow*. Choose the environment, and optionally a commit SHA; the default is the head
of `main`. The workflow:

| # | Step | What happens |
|---|---|---|
| 0 | Secrets | Creates the Secrets Manager secrets, then `scripts/init-secrets.sh` fills **only empty ones**: origin header, RS256 JWK set, client secrets, HMAC key, DB passwords, first-admin password. It never overwrites a value and never prints one |
| 1 | Release set | Resolves the image digest of each service and checks that each Lambda jar exists for the SHA. Writes `release.auto.tfvars.json` |
| 2 | Phase 1 apply | Only what the one-off tasks need: network, RDS, cluster, task definitions |
| 3 | DB bootstrap | Runs the `db-bootstrap` ECS task inside the VPC. It creates each database with its `*_migrator` / `*_app` users and sets their passwords from Secrets Manager. Idempotent |
| 4 | Migrations | One Liquibase task per service, as `*_migrator`. Changes are backward-compatible only (ADR-013) |
| 5 | Phase 2 apply | Everything else. ECS services roll (the circuit breaker rolls back a failed deployment), Lambdas publish new versions. Waits until every service is stable |
| 6 | Lambda aliases | Moves each function's `live` alias, which its SQS trigger uses, to the new version |
| 7 | SPA | Builds `web/`, syncs it to S3 (immutable assets cached for a year, `index.html` no-cache) and invalidates CloudFront |

The first release of an environment takes about 30–40 minutes, mostly RDS and CloudFront creation. Later releases
take about 10–15 minutes.

**Sign in.** Open `https://<domain_name>` and sign in as `bootstrap_admin_email`. Read the password once, then
change it in *Profile → Password*:

```bash
aws secretsmanager get-secret-value --secret-id teampulse-<env>/bootstrap-admin-password \
  --query SecretString --output text
```

Then create the organisation's people in *Admin → People*. No demo data is seeded in AWS.

### Deploying without GitHub Actions

The same steps work by hand from a machine with the deploy role, in the order of the table above:

```bash
cd deployment/aws/envs/dev
terraform init
terraform apply -target=module.teampulse.aws_secretsmanager_secret.app -target=module.teampulse.aws_secretsmanager_secret.db
../../scripts/init-secrets.sh dev
# write release.auto.tfvars.json: {"image_digests": {...}, "lambda_artifact_versions": {...}}
terraform apply          # then run the db-bootstrap and migration tasks (terraform output pre_deploy) and apply again
```

`.github/workflows/release.yml` is the reference for the exact commands.

## 7. Operating

| Task | How |
|---|---|
| **Roll back a service** | Re-run *release* with the previous SHA. ECS also rolls back a failed deployment on its own |
| **Roll back a Lambda** | `aws lambda update-alias --function-name <fn> --name live --function-version <previous>` |
| **Rotate the signing key** | Add a new key to the `auth-signing-keys` JWK set, set it active, and keep the old one until its tokens expire (ADR-005) |
| **Rotate a DB password** | Put a new value in `teampulse-<env>/db/<db>-app`, re-run *release* (db-bootstrap sets it), then restart the service |
| **Reset a forgotten password** | An org admin opens *Admin → People → (person) → Password*. Resetting also unlocks the account |
| **Alarms** | Every alarm's description links to its runbook in [`runbooks/`](runbooks/) |
| **Inspect a one-off task** | CloudWatch Logs `/ecs/teampulse-<env>/db-bootstrap` and each service's `/ecs/teampulse-<env>/<service>` |
| **Tear down** | `cd deployment/aws/envs/<env> && terraform destroy`. Dev has no deletion protection; staging and prod do, so disable it first. Bootstrap resources (ECR, state buckets) stay |

## 8. Cost (dev, ap-south-1, on-demand, approximate)

| Item | Sizing | ≈ USD / month |
|---|---|---|
| ECS Fargate (ARM64) | 7 tasks × 0.5 vCPU / 1 GB, plus ADOT sidecars | 100 |
| RDS PostgreSQL | `db.t4g.medium`, single-AZ, 20 GB, backups | 60 |
| NAT gateway | 1, light traffic | 45 |
| CloudWatch | logs, metrics, alarms, Container Insights, dashboard | 30 |
| ALB | 1, low LCU | 20 |
| CloudFront + WAF | web ACL + managed rules, light traffic | 15 |
| Secrets Manager + KMS | about 20 secrets, 1 key | 10 |
| DynamoDB, SQS, EventBridge, Lambda, SES, S3 | on-demand, low volume | 10 |
| **Total** | | **≈ 290** |

To cut it further:

- Stop the ECS services and the RDS instance outside working hours: about −40 %.
- Use Fargate Spot for dev.
- Turn off Container Insights.

Staging and prod run Multi-AZ RDS, a NAT per AZ, interface endpoints and at least 2–3 tasks per service. Budget
about 2.5–4× dev before traffic.
