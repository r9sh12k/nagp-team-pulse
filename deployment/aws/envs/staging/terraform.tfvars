# Non-secret, environment-specific inputs. Account-specific ARNs are placeholders to fill per account.
domain_name                = "staging.teampulse.example.com"
hosted_zone_id             = "Z0000000000000000000"
alb_certificate_arn        = "arn:aws:acm:ap-south-1:000000000000:certificate/00000000-0000-0000-0000-000000000000"
alb_origin_domain          = "origin.staging.teampulse.example.com"
cloudfront_certificate_arn = "arn:aws:acm:us-east-1:000000000000:certificate/00000000-0000-0000-0000-000000000000"
ecr_registry               = "000000000000.dkr.ecr.ap-south-1.amazonaws.com"
artifact_bucket            = "teampulse-artifacts-000000000000" # bootstrap output ARTIFACT_BUCKET
dmarc_report_address       = "dmarc@example.com"
bootstrap_admin_email      = "admin@example.com" # your first org admin (password: init-secrets.sh)
