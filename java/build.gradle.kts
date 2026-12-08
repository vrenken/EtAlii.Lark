plugins {
    `java-library`
    id("com.vanniktech.maven.publish") version "0.37.0"
}

// The release workflow passes the version (from the tag) and the verified Maven Central namespace.
group = providers.gradleProperty("group").filter { it.isNotBlank() }.getOrElse("net.etalii")
version = providers.gradleProperty("version").filter { it != "unspecified" }.getOrElse("0.1.0")

repositories {
    mavenCentral()
}

mavenPublishing {
    publishToMavenCentral()
    // Signing only when a key is given, so that a local publishToMavenLocal works without one.
    if (providers.gradleProperty("signingInMemoryKey").isPresent) {
        signAllPublications()
    }
    coordinates(group.toString(), "etalii-lark", version.toString())
    pom {
        name = "EtAlii.Lark"
        description = "A port of the Lark parsing toolkit (LALR(1)) to Java."
        url = "https://github.com/vrenken/EtAlii.Lark"
        licenses {
            license {
                name = "MIT"
                url = "https://github.com/vrenken/EtAlii.Lark/blob/develop/LICENSE"
            }
        }
        developers {
            developer {
                id = "vrenken"
                name = "Peter Vrenken"
                url = "https://github.com/vrenken"
            }
        }
        scm {
            url = "https://github.com/vrenken/EtAlii.Lark"
            connection = "scm:git:https://github.com/vrenken/EtAlii.Lark.git"
            developerConnection = "scm:git:ssh://git@github.com/vrenken/EtAlii.Lark.git"
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    // Java 17 bytecode, so the library runs in every current JVM host, IntelliJ's included.
    options.release = 17
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-serial", "-Werror"))
}

tasks.named<JavaCompile>("compileTestJava") {
    // Gson's annotations name classes the test class path doesn't hold.
    options.compilerArgs.add("-Xlint:-classfile")
}

tasks.withType<Javadoc>().configureEach {
    (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:none", "-quiet")
}

dependencies {
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("com.google.code.gson:gson:2.11.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    // The language-neutral conformance suite the other packages run too.
    systemProperty("etalii.lark.conformance", rootDir.resolve("../conformance").absolutePath)
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
