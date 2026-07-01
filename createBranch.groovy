#!/usr/bin/env groovy

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.net.HttpURLConnection
import java.net.URL

String tokenFilePath = 'github_token.txt'
String token = null
try {
    token = new File(tokenFilePath).text.trim()
} catch (Exception e) {
    // file may not exist or be unreadable
}

if (!token) {
    println "Error: GitHub token not found in ${tokenFilePath}."
    println "Please create ${tokenFilePath} with your token and keep it out of source control."
    System.exit(1)
}



Map resolveRepoAndBranches(String[] cliArgs) {
    if (!cliArgs || cliArgs.length == 0) {
        throw new IllegalArgumentException("Usage: groovy createBranch.groovy <newBranch> [<baseBranch>]\n       groovy createBranch.groovy <owner/repo> <newBranch> [<baseBranch>]\n       groovy createBranch.groovy <github-url> <newBranch> [<baseBranch>]")
    }

    String repoInput
    String newBranch
    String baseBranch = 'main'


    if (looksLikeRepoInput(cliArgs[0])) {
        repoInput = cliArgs[0]
        newBranch = cliArgs.length > 1 ? cliArgs[1] : null
        baseBranch = cliArgs.length > 2 ? cliArgs[2] : 'main'
        println "repoInput resolved as: ${repoInput}"

    } else {
        repoInput = detectRepoFromGitRemote()
        newBranch = cliArgs[0]
        baseBranch = cliArgs.length > 1 ? cliArgs[1] : 'main'
        println "repoInput resolved as: ${repoInput}"
        
    }

    if (!newBranch) {
        throw new IllegalArgumentException("A new branch name is required.")
    }

    

    Map repo = parseRepoInput(repoInput)
    return [owner: repo.owner, repo: repo.repo, newBranch: newBranch, baseBranch: baseBranch]
}

boolean looksLikeRepoInput(String value) {
    if (!value) {
        return false
    }
    return value.startsWith('http://') || value.startsWith('https://') || value.startsWith('git@') || (value.contains('/') && value.count('/') == 1 && !value.contains(' '))
}

Map parseRepoInput(String input) {
    if (input.startsWith('http://') || input.startsWith('https://')) {
        def matcher = (input =~ /https?:\/\/github\.com\/([^\/]+)\/([^\/]+?)(?:\.git)?\/?$/)
        if (matcher.find()) {
            return [owner: matcher.group(1), repo: matcher.group(2)]
        }
    }

    if (input.startsWith('git@github.com:')) {
        String withoutPrefix = input.replace('git@github.com:', '')
        def parts = withoutPrefix.split('/')
        if (parts.length >= 2) {
            return [owner: parts[0], repo: parts[1].replace('.git', '')]
        }
    }

    if (input.contains('/')) {
        def parts = input.split('/')
        if (parts.length == 2) {
            return [owner: parts[0], repo: parts[1]]
        }
    }

    throw new IllegalArgumentException("Could not parse GitHub repository from '${input}'.")
}

String detectRepoFromGitRemote() {
    def process = ['git', 'remote', 'get-url', 'origin'].execute()
    process.waitFor()
    if (process.exitValue() != 0) {
        throw new IllegalArgumentException("Could not determine the GitHub repository from git remote. Run from a repo clone or pass owner/repo as the first argument.")
    }
    return process.text.trim()
}

String getRef(String apiBase, String branch, String token) {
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

void createBranch(String apiBase, String branch, String sha, String token) {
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
        throw new RuntimeException("Failed to create branch '${branch}': ${connection.responseCode} ${connection.responseMessage} ${error.message}")
    }

    def response = new JsonSlurper().parse(connection.inputStream)
    println "Branch created: ${response.ref}"
}

try {
    Map repoInfo = resolveRepoAndBranches(args)
    String owner = repoInfo.owner
    String repo = repoInfo.repo
    String newBranch = repoInfo.newBranch
    String baseBranch = repoInfo.baseBranch
    String apiBase = "https://api.github.com/repos/${owner}/${repo}"

    println "Finding base branch SHA for '${baseBranch}' in ${owner}/${repo}..."
    String baseSha = getRef(apiBase, baseBranch, token)
    println "Base SHA: ${baseSha}"
    println "Creating new branch '${newBranch}' from '${baseBranch}'..."
    createBranch(apiBase, newBranch, baseSha, token)
    println "Done."
} catch (Exception e) {
    println "Error: ${e.message}"
    System.exit(1)
}
