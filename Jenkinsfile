// Multibranch pipeline: Build + Test -> Snyk Open Source scan -> publish SARIF to CloudBees Unify -> image -> Helm deploy.
// Fictional demo. App adapted from the income sample (Income-single-pipeline/fitness-single-pipeline-tracker).
// Requires Jenkins credentials: snyk-token (Secret text), nexus-repo-credentials (Username/Password),
// cloudbees-unify-api-token (Secret text, only for the Run API fallback).
// Unify publish: native registerSecurityScan (documented for Multibranch, scanner "Snyk" is in the supported list),
// with the Unify Run API as fallback when the native step fails (it returned 404 errorCode=5 in earlier tests).

pipeline {
  agent {
    kubernetes {
      yaml '''
apiVersion: v1
kind: Pod
metadata:
  labels:
    jenkins: agent
spec:
  serviceAccountName: jenkins-agents
  containers:
  - name: jnlp
    resources:
      requests: {cpu: 10m, memory: 256Mi}
      limits: {cpu: 500m, memory: 512Mi}
  - name: maven
    image: maven:3.9-eclipse-temurin-17
    command: ["sleep"]
    args: ["99d"]
    resources:
      requests: {cpu: 100m, memory: 512Mi}
      limits: {cpu: "2", memory: 2Gi}
    volumeMounts:
    - {name: m2, mountPath: /root/.m2}
  - name: kaniko
    image: gcr.io/kaniko-project/executor:debug
    command: ["sleep"]
    args: ["99d"]
    resources:
      requests: {cpu: 50m, memory: 256Mi}
  - name: helm
    image: alpine/k8s:1.29.2
    command: ["sleep"]
    args: ["99d"]
    resources:
      requests: {cpu: 10m, memory: 64Mi}
  volumes:
  - {name: m2, emptyDir: {}}
'''
    }
  }
  options {
    buildDiscarder(logRotator(numToKeepStr: '10'))
    timeout(time: 40, unit: 'MINUTES')
  }
  parameters {
    booleanParam(name: 'DEPLOY', defaultValue: true, description: 'Run the Helm deploy stage')
    booleanParam(name: 'UNIFY_API_FALLBACK', defaultValue: false, description: 'Use the Unify Run API when a native Unify step fails (default: native steps only, as in the IGS multibranch sample)')
    string(name: 'SNYK_ORG', defaultValue: 'analla', description: 'Snyk organization slug')
    string(name: 'COMPONENT_ID', defaultValue: '89b63eee-6235-4cd9-8876-ad5821301bb1', description: 'Unify component id (Run API fallback only)')
  }
  environment {
    SNYK_ORG        = "${params.SNYK_ORG ?: 'analla'}"
    UNIFY_COMPONENT_ID = "${params.COMPONENT_ID ?: '89b63eee-6235-4cd9-8876-ad5821301bb1'}"
    APP_NAME        = 'snyk-fitness-demo'
    SNYK_TOKEN      = credentials('snyk-token')
    REGISTRY        = 'nexus-docker.34.75.0.106.nip.io'
    IMAGE_TAG       = "${env.BRANCH_NAME.replaceAll('[^A-Za-z0-9_.-]', '-')}-${env.BUILD_NUMBER}"
    UNIFY_API_BASE  = 'https://api.cloudbees.io'
    DEPLOY_NS       = 'snyk-demo'
    UNIFY_ENVIRONMENT = 'snyk-multibranch-dev'
  }
  stages {
    stage('Build and test') {
      steps {
        container('maven') {
          sh 'mvn -B clean package -Dmaven.repo.local=/root/.m2/repository'
        }
      }
      post {
        always {
          junit allowEmptyResults: true, testResults: 'target/surefire-reports/*.xml'
          archiveArtifacts artifacts: 'target/*.jar', allowEmptyArchive: true, fingerprint: true
        }
      }
    }
    stage('Snyk scan') {
      steps {
        container('maven') {
          script {
            // exit code: 0 = no issues, 1 = issues found (build UNSTABLE, not failed), 2+ = scan could not run
            def rc = sh(returnStatus: true, script: '''
              set -u
              ARCH=$(uname -m); BIN=snyk-linux; [ "$ARCH" = "aarch64" ] && BIN=snyk-linux-arm64
              mkdir -p .snyk-bin
              curl -sSfL -o .snyk-bin/snyk "https://downloads.snyk.io/cli/stable/$BIN"
              chmod +x .snyk-bin/snyk
              .snyk-bin/snyk --version
              # SNYK_TOKEN is read by the CLI from the environment (bound credential), never printed
              .snyk-bin/snyk test --file=pom.xml --org="${SNYK_ORG}" --severity-threshold=low \
                --sarif-file-output=snyk.sarif --json-file-output=snyk.json
              RC=$?
              echo "snyk test exit code: $RC"
              exit $RC
            ''')
            echo "snyk test returned ${rc}"
            if (rc == 1) {
              unstable('Snyk found vulnerabilities (expected for this demo)')
            } else if (rc != 0) {
              error("Snyk scan failed to run (exit ${rc})")
            }
            // creates or updates the project in the Snyk UI (no manual project needed [unverified, check Snyk UI])
            sh '''.snyk-bin/snyk monitor --file=pom.xml --org="${SNYK_ORG}" --project-name="${APP_NAME}/${BRANCH_NAME}" || echo "snyk monitor failed (non-fatal)"'''
          }
        }
      }
      post {
        always { archiveArtifacts artifacts: 'snyk.sarif,snyk.json', allowEmptyArchive: true }
      }
    }
    // Native Unify step, as in the IGS multibranch sample (sample-spring-boot-app). The Run API is used only when the
    // job parameter UNIFY_API_FALLBACK is true (the native step answered 404 errorCode=5 on this component in earlier tests).
    stage('Publish Snyk results to Unify') {
      steps {
        script {
          try {
            registerSecurityScan(artifacts: 'snyk.sarif', format: 'sarif', scanner: 'Snyk', archive: true)
            echo 'registerSecurityScan (native) succeeded'
          } catch (e) {
            echo "registerSecurityScan (native) failed: ${e.message}"
            if (params.UNIFY_API_FALLBACK == true) {
              container('maven') {
                withCredentials([string(credentialsId: 'cloudbees-unify-api-token', variable: 'UNIFY_TOKEN')]) {
                  def unify = load 'unify-integration.groovy'
                  env.UNIFY_RUN_ID = unify.createRun(env.UNIFY_COMPONENT_ID, env.BRANCH_NAME, env.JOB_NAME, env.BUILD_URL, (env.GIT_COMMIT ?: ''), env.BUILD_NUMBER)
                  echo "Unify run id (Run API fallback): ${env.UNIFY_RUN_ID}"
                  unify.registerSecurityResult(env.UNIFY_COMPONENT_ID, env.UNIFY_RUN_ID, "${env.WORKSPACE}/snyk.sarif", 'Snyk', 'sarif')
                }
              }
            } else {
              unstable('Native registerSecurityScan failed and UNIFY_API_FALLBACK is false')
            }
          }
        }
      }
    }
    // JUnit results to the Unify run (Test results tab). Same approach as the IGS income Jenkinsfile: each surefire XML is
    // wrapped in a <testsuites> root with the suite attributes copied up, uploaded as multipart through the Run API.
    stage('Publish test results to Unify (Run API fallback)') {
      when { expression { params.UNIFY_API_FALLBACK == true } }
      steps {
        catchError(buildResult: 'UNSTABLE', stageResult: 'FAILURE', message: 'Unify test-results upload failed') {
          container('maven') {
            withCredentials([string(credentialsId: 'cloudbees-unify-api-token', variable: 'UNIFY_TOKEN')]) {
              script {
                def unify = load 'unify-integration.groovy'
                if (!env.UNIFY_RUN_ID) {
                  env.UNIFY_RUN_ID = unify.createRun(env.UNIFY_COMPONENT_ID, env.BRANCH_NAME, env.JOB_NAME, env.BUILD_URL, (env.GIT_COMMIT ?: ''), env.BUILD_NUMBER)
                }
                def files = sh(script: "find target/surefire-reports -name '*.xml' 2>/dev/null || true", returnStdout: true).trim().split('\n').findAll { it }
                if (files.isEmpty()) { echo 'No surefire XML reports found, nothing to upload' }
                files.eachWithIndex { f, idx ->
                  def w = "${env.WORKSPACE}/.unify-junit-${idx}.xml"
                  sh """
                    ATTRS=\$(grep -o '<testsuite [^>]*>' ${f} | head -1 | sed 's/<testsuite //; s/>\$//')
                    echo "<?xml version=\\"1.0\\" encoding=\\"UTF-8\\"?><testsuites \$ATTRS>" > ${w}
                    grep -v '<?xml' ${f} >> ${w}
                    echo '</testsuites>' >> ${w}
                  """
                  unify.publishTestResults(env.UNIFY_COMPONENT_ID, env.UNIFY_RUN_ID, w)
                  echo "Test results uploaded: ${f}"
                }
              }
            }
          }
        }
      }
    }
    stage('Build image') {
      when { expression { params.DEPLOY != false } }
      steps {
        container('kaniko') {
          withCredentials([usernamePassword(credentialsId: 'nexus-repo-credentials', usernameVariable: 'NEXUS_USER', passwordVariable: 'NEXUS_PASS')]) {
            sh '''
              AUTH=$(printf '%s:%s' "$NEXUS_USER" "$NEXUS_PASS" | base64 | tr -d '\\n')
              mkdir -p /kaniko/.docker
              printf '{"auths":{"%s":{"auth":"%s"}}}' "$REGISTRY" "$AUTH" > /kaniko/.docker/config.json
              /kaniko/executor --context="$(pwd)" --dockerfile=Dockerfile \
                --destination="$REGISTRY/$APP_NAME:$IMAGE_TAG" --insecure --skip-tls-verify
            '''
          }
        }
      }
    }
    stage('Deploy (Helm)') {
      when { expression { params.DEPLOY != false } }
      steps {
        container('helm') {
          sh '''
            helm upgrade --install "$APP_NAME" k8s/helm-chart -n "$DEPLOY_NS" \
              --set replicaCount=1 --set image.repository="$REGISTRY/$APP_NAME" --set image.tag="$IMAGE_TAG" \
              --set image.pullPolicy=IfNotPresent --set ingress.enabled=false --set service.type=ClusterIP \
              --set resources.requests.cpu=50m --set resources.requests.memory=256Mi \
              --wait --timeout 5m
            kubectl -n "$DEPLOY_NS" get pods -l app=fitness-tracker
          '''
        }
      }
    }
    // Registers the pushed image as a build artifact and the Helm release as a deployment to the Unify environment
    // (Run API; the environment must already exist in Unify, names are case-sensitive; IGS finding 2026-10-30).
    // Uses the run created for the Snyk upload; creates one when the native registerSecurityScan succeeded.
    stage('Register artifact and deployment in Unify') {
      when { expression { params.DEPLOY != false } }
      steps {
        script {
          def img = "https://${env.REGISTRY}/${env.APP_NAME}:${env.IMAGE_TAG}"
          try {
            // native steps, same calls as the IGS multibranch sample (vars/unifyPublisher.groovy)
            env.DOCKER_ARTIFACT_ID = registerBuildArtifactMetadata(
              name: 'docker-image', version: env.IMAGE_TAG, url: img, type: 'Docker',
              label: "snyk,${env.BRANCH_NAME},build-${env.BUILD_NUMBER}")
            echo "Artifact registered (native), id ${env.DOCKER_ARTIFACT_ID}"
            registerDeployedArtifactMetadata(
              artifactId: env.DOCKER_ARTIFACT_ID, targetEnvironment: env.UNIFY_ENVIRONMENT,
              labels: "namespace=${env.DEPLOY_NS}")
            echo "Deployment registered (native) to ${env.UNIFY_ENVIRONMENT}"
          } catch (e) {
            echo "Native artifact/deployment registration failed: ${e.message}"
            if (params.UNIFY_API_FALLBACK == true) {
              container('maven') {
                withCredentials([string(credentialsId: 'cloudbees-unify-api-token', variable: 'UNIFY_TOKEN')]) {
                  def unify = load 'unify-integration.groovy'
                  if (!env.UNIFY_RUN_ID) {
                    env.UNIFY_RUN_ID = unify.createRun(env.UNIFY_COMPONENT_ID, env.BRANCH_NAME, env.JOB_NAME, env.BUILD_URL, (env.GIT_COMMIT ?: ''), env.BUILD_NUMBER)
                  }
                  def artifactId = unify.registerArtifact(env.UNIFY_COMPONENT_ID, env.UNIFY_RUN_ID, [
                    name: 'docker-image', url: img, version: env.IMAGE_TAG, type: 'container', label: "snyk,${env.BRANCH_NAME}"])
                  unify.registerDeployment(env.UNIFY_COMPONENT_ID, env.UNIFY_RUN_ID, env.UNIFY_ENVIRONMENT, [
                    name: 'docker-image', url: img, version: env.IMAGE_TAG, type: 'container', label: "snyk,${env.BRANCH_NAME}", artifactId: artifactId])
                }
              }
            } else {
              unstable('Native artifact/deployment registration failed and UNIFY_API_FALLBACK is false')
            }
          }
        }
      }
    }
  }
  post {
    always {
      script {
        if (env.UNIFY_RUN_ID) {
          container('maven') {
            withCredentials([string(credentialsId: 'cloudbees-unify-api-token', variable: 'UNIFY_TOKEN')]) {
              def unify = load 'unify-integration.groovy'
              def st = currentBuild.currentResult == 'FAILURE' ? 'FAILED' : 'SUCCEEDED'
              try { unify.finalizeRun(env.UNIFY_COMPONENT_ID, env.UNIFY_RUN_ID, st) } catch (e) { echo "finalize failed: ${e.message}" }
            }
          }
        }
      }
    }
  }
}
