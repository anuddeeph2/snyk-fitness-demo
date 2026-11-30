// CloudBees Unify Run API integration — loaded via `load()` from the Jenkinsfile
// so the Jenkinsfile itself only contains Jenkins/build concerns (checkout, maven
// build, SonarQube scan, image push, NexusIQ scan, etc). Every call that talks to
// the Unify Run API directly (this component has no SCM integration, so the native
// registerBuildArtifactMetadata/registerDeployedArtifactMetadata pipeline steps
// can't resolve/attach data to it) lives here instead.
//
// Loaded with `def unify = load "${WORKSPACE}/unify-integration.groovy"` from a
// `script{}` block after checkout — the returned object's methods run in the same
// Pipeline CPS context, so `sh`, `error`, etc. are available without extra wiring.
// UNIFY_TOKEN and UNIFY_API_BASE must already be set in env (via credentials()/the
// environment block) before any of these functions are called.

// UNIFY_TOKEN is referenced as a literal shell var ($UNIFY_TOKEN, escaped below),
// not Groovy-interpolated — credentials() bindings are auto-exported into the shell
// env for sh steps, so the token is resolved by bash at runtime instead of being
// baked into the pipeline's CPS script text (which Jenkins flags as "insecure
// interpolation of sensitive variables", since that text can leak via replay
// scripts/build.xml even with console masking).
def callUnify(method, path, extraCurlArgs) {
    def response = sh(
        script: """
            curl -s -w '\\n%{http_code}' -X ${method} \\
              '${env.UNIFY_API_BASE}${path}' \\
              -H "Authorization: Bearer \$UNIFY_TOKEN" \\
              ${extraCurlArgs}
        """,
        returnStdout: true
    ).trim()
    def lines    = response.split('\n')
    def httpCode = lines[-1]
    def respBody = lines.size() > 1 ? lines[0..-2].join('\n') : ''
    if (!(httpCode ==~ /^2\d\d$/)) {
        error("Unify API ${method} ${path} failed with HTTP ${httpCode}: ${respBody}")
    }
    return respBody
}

// readJSON (Pipeline Utility Steps) isn't installed on this controller — pull a
// top-level string field out of a JSON response with grep/sed instead of parsing
// it properly. Only good for flat "field":"value" pairs (runId, the first
// artifactId in an artifacts[] array) — good enough for what callUnify's
// responses need here.
def extractJsonField(json, field) {
    def escaped = json.replace("'", "'\\''")
    return sh(
        script: "printf '%s' '${escaped}' | grep -o '\"${field}\"[[:space:]]*:[[:space:]]*\"[^\"]*\"' | head -1 | sed -E 's/.*:[[:space:]]*\"//; s/\"\$//'",
        returnStdout: true
    ).trim()
}

def createRun(componentId, branchName, jobName, buildUrl, commitSha, buildNumber) {
    def startedAt = sh(script: "date -u '+%Y-%m-%dT%H:%M:%SZ'", returnStdout: true).trim()
    def body = groovy.json.JsonOutput.toJson([
        scmRef      : "refs/heads/${branchName}",
        workflowName: jobName,
        toolType    : "JENKINS",
        url         : buildUrl,
        trigger     : "PUSH",
        actorName   : "jenkins",
        status      : "STARTED",
        startedAt   : startedAt,
        commitSha   : commitSha,
        runNumber   : buildNumber.toInteger()
    ])
    def respBody = callUnify(
        "POST",
        "/v4/components/${componentId}/runs",
        "-H 'Content-Type: application/json' -d '${body}'"
    )
    return extractJsonField(respBody, "runId")
}

def registerArtifact(componentId, runId, artifactMap) {
    def body = groovy.json.JsonOutput.toJson([artifacts: [artifactMap]])
    def respBody = callUnify(
        "POST",
        "/v4/components/${componentId}/runs/${runId}/artifacts",
        "-H 'Content-Type: application/json' -d '${body}'"
    )
    return extractJsonField(respBody, "artifactId")
}

def registerDeployment(componentId, runId, environmentName, artifactRef) {
    def body = groovy.json.JsonOutput.toJson([
        environment       : environmentName,
        artifactReferences: [artifactRef]
    ])
    callUnify(
        "POST",
        "/v4/components/${componentId}/runs/${runId}/deployments",
        "-H 'Content-Type: application/json' -d '${body}'"
    )
}

def publishTestResults(componentId, runId, wrappedFilePath) {
    callUnify(
        "POST",
        "/v4/components/${componentId}/runs/${runId}/test-results",
        "--form file=\"@${wrappedFilePath}\" -k"
    )
}

// scanner and format are sent as extra multipart fields (plain upload returned 202 without a tool name in the
// CodeQL test, 2026-11-30; see STEPS-evidence-codeql-dependabot.md). Run API paths are not in the public docs.
def registerSecurityResult(componentId, runId, sarifFilePath, scanner = 'Snyk', format = 'sarif') {
    callUnify(
        "POST",
        "/v4/components/${componentId}/runs/${runId}/security-results",
        "-F 'file=@${sarifFilePath}' -F 'scanner=${scanner}' -F 'format=${format}'"
    )
}

def finalizeRun(componentId, runId, status, extraFields = [:]) {
    def endedAt = sh(script: "date -u '+%Y-%m-%dT%H:%M:%SZ'", returnStdout: true).trim()
    def body = groovy.json.JsonOutput.toJson([status: status, endedAt: endedAt] + extraFields)
    callUnify(
        "PATCH",
        "/v4/components/${componentId}/runs/${runId}",
        "-H 'Content-Type: application/json' -d '${body}'"
    )
}

return this
