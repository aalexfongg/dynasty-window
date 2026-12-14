# infra

AWS CDK (Java) app, built in phase 6. It will define:

- RDS PostgreSQL (free-tier instance) for cached league data and daily value caches
- App Runner service for the Spring Boot API
- S3 bucket + CloudFront distribution for the frontend
- The daily refresh Lambda (see `../lambda`) on an EventBridge schedule
