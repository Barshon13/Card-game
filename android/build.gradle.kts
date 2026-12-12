plugins {
    id("com.android.application") version "8.9.1" apply false
    id("org.jetbrains.kotlin.android") version "2.1.10" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.10" apply false
    id("com.google.gms.google-services") version "4.4.2" apply false
}

// TEMP diagnostic: surface build failure cause as CI annotations
// (Actions log download needs auth). Remove once CI is green.
gradle.buildFinished {
    val failure = this.failure
    if (failure != null) {
        var e: Throwable? = failure
        while (e != null) {
            println("::error::BUILDFAIL: ${e.javaClass.simpleName}: ${e.message?.take(500)}")
            e = e.cause
        }
        val testResults = file("app/build/test-results/testDebugUnitTest")
        testResults.listFiles()?.filter { it.extension == "xml" }?.forEach { xml ->
            val text = xml.readText()
            Regex("""<failure message="([^"]*)"""").findAll(text).forEach { m ->
                println("::error::TESTFAIL ${xml.name}: ${m.groupValues[1].take(500)}")
            }
            Regex("""<error message="([^"]*)"""").findAll(text).forEach { m ->
                println("::error::TESTERR ${xml.name}: ${m.groupValues[1].take(500)}")
            }
        }
        file("app/build/reports").walkTopDown()
            .filter { it.isFile && it.name.contains("lint") && it.extension == "xml" }
            .forEach { lint ->
                Regex("""<issue[^>]*severity="([^"]*)"[^>]*message="([^"]*)"""")
                    .findAll(lint.readText()).take(20).forEach { m ->
                        println("::error::LINT ${m.groupValues[1]}: ${m.groupValues[2].take(400)}")
                    }
            }
    }
}

// TEMP diagnostic 2: dump Kotlin compiler errors as annotations.
// Compiler "e: file:line:col message" lines land in the Gradle daemon
// log and worker logs under ~/.gradle; also capture project output.
val capturedCompilerLines = mutableListOf<String>()
logging.addStandardOutputListener(org.gradle.api.Action<CharSequence> { msg ->
    val t = msg.toString().trim()
    if (t.startsWith("e:") || t.contains("error:")) capturedCompilerLines.add(t)
})
logging.addStandardErrorListener(org.gradle.api.Action<CharSequence> { msg ->
    val t = msg.toString().trim()
    if (t.startsWith("e:") || t.contains("error:")) capturedCompilerLines.add(t)
})
gradle.buildFinished {
    if (this.failure != null) {
        val seen = linkedSetOf<String>()
        capturedCompilerLines.forEach { seen.add(it) }
        val home = System.getProperty("user.home")
        val roots = listOf(
            file("$home/.gradle/daemon"),
            file("$home/.gradle/kotlin"),
            file("$home/.gradle/workers"),
            file("app/build/kotlin"),
        )
        roots.forEach { dir ->
            if (dir.exists()) {
                dir.walkTopDown()
                    .filter { it.isFile && (it.extension == "log" || it.name.startsWith("errors-")) }
                    .sortedByDescending { it.lastModified() }
                    .take(6)
                    .forEach { log ->
                        runCatching {
                            log.readLines()
                                .map { it.trim() }
                                .filter { it.startsWith("e:") || it.contains(" error: ") }
                                .forEach { seen.add(it) }
                        }
                    }
            }
        }
        if (seen.isEmpty()) println("::error::KOTLIN: no compiler lines captured")
        seen.take(50).forEach { line ->
            println("::error::KOTLIN: ${line.take(700)}")
        }
    }
}
