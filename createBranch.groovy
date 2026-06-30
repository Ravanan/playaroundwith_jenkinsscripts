#!/usr/bin/env groovy

import groovy.json.JsonSlurper
import groovy.json.JsonOutput

if (args.length < 4) {
    println "Usage: groovy createBranch.groovy <owner> <repo> <newBranch> <baseBranch>"
    println "Environment variable GITHUB_TOKEN must be set."
    System.exit(1)
}

String owner = args[0]
String repo = args[1]
String newBranch = args[2]
String baseBranch = args[3]
String token = System.getenv('GITHUB_TOKEN')

if (!token) {
    println "Error: GITHUB_TOKEN environment variable is not set."
    System.exit(1)
}

String apiBase = "https://api.github.com/repos/${owner}/${repo}"

String getRef(String branch) {
    String url = "${apiBase}/git/ref/heads/${branch}"
    HttpURLConnection connection = new URL(url).openConnection()
    connection.setRequestMethod('GET')
    connection.setRequestProperty('Authorization', "Bearer ${token}")
    connection.setRequestProperty('Accept', 'application/vnd.github+json')

    if (connection.responseCode != 200) {
        throw new RuntimeException("Failed to fetch ref for branch '${branch}': ${connection.responseCode} ${connection.responseMessage}")
    }

    def response = new JsonSlurper().parse(connection.inputStream)
    return response.object.sha
}

void createBranch(String branch, String sha) {
    String url = "${apiBase}/git/refs"
    HttpURLConnection connection = new URL(url).openConnection()
    connection.setRequestMethod('POST')
    connection.setDoOutput(true)
    connection.setRequestProperty('Authorization', "Bearer ${token}")
    connection.setRequestProperty('Accept', 'application/vnd.github+json')
    connection.setRequestProperty('Content-Type', 'application/json')

    def payload = [
        ref: "refs/heads/${branch}",
        sha: sha
    ]

    connection.outputStream.withWriter('UTF-8') { it.write(JsonOutput.toJson(payload)) }

    if (connection.responseCode != 201) {
        def error = new JsonSlurper().parse(connection.errorStream)
        throw new RuntimeException("Failed to create branch '${branch}': ${connection.responseCode} ${connection.responseMessage} " + error.message)
    }

    def response = new JsonSlurper().parse(connection.inputStream)
    println "Branch created: ${response.ref}"
}

try {
    println "Finding base branch SHA for '${baseBranch}'..."
    String baseSha = getRef(baseBranch)
    println "Base SHA: ${baseSha}"
    println "Creating new branch '${newBranch}' from '${baseBranch}'..."
    createBranch(newBranch, baseSha)
    println "Done."
} catch (Exception e) {
    println "Error: ${e.message}"
    System.exit(1)
}
