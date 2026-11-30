# snyk-fitness-demo

Fictional demo. Spring Boot sample app (adapted from the income fitness-tracker sample) used to test Snyk Open Source
scans from CloudBees CI and publishing the SARIF results to CloudBees Unify.

- `Jenkinsfile`: Multibranch pipeline (build, test, Snyk, native registerSecurityScan with Run API fallback, image, Helm deploy).
- `Jenkinsfile.single`: single Pipeline job (same stages, Unify Run API only).
- `unify-integration.groovy`: Unify Run API wrapper used by both.

No secrets in this repo. Jenkins credentials used: `snyk-token`, `nexus-repo-credentials`, `cloudbees-unify-api-token`.
