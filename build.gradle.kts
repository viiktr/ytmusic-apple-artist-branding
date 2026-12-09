plugins {
    id("java-library")
}

group = "dev.viiktr.ytmusicbranding"
version = "0.1.0"

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.json:json:20240303")
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

sourceSets {
    main {
        java.setSrcDirs(listOf("android/src/main/java"))
    }
    test {
        java.setSrcDirs(listOf("android/src/test/java"))
    }
}

tasks.test {
    useJUnitPlatform()
}
