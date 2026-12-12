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

// TEMP diagnostic 2: dump Kotlin compiler error logs as annotations.
gradle.buildFinished {
    if (this.failure != null) {
        val home = System.getProperty("user.home")
        val candidates = listOf(
            file("$home/.gradle/kotlin/errors"),
            file("app/build/kotlin"),
        )
        candidates.forEach { dir ->
            if (dir.exists()) {
                dir.walkTopDown()
                    .filter { it.isFile && (it.extension == "log" || it.name.startsWith("errors-")) }
                    .forEach { log ->
                        log.readLines().filter { it.contains("error:") || it.startsWith("e:") }
                            .take(40).forEach { line ->
                                println("::error::KOTLIN: ${line.take(600)}")
                            }
                    }
            }
        }
    }
}
