plugins { id("com.android.application") }

android {
    namespace = "com.nullxoid.android.models"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.nullxoid.android.models"
        testInstrumentationRunner = "com.nullxoid.android.models.test.DownloaderBoundaryProbe"
        minSdk = 31
        targetSdk = 36
        versionCode = 7
        versionName = "0.3.3"
        manifestPlaceholders["edgePackage"] = "com.nullxoid.android.edge"
    }
    buildTypes.named("debug") {
        applicationIdSuffix = ".testbuild"
        manifestPlaceholders["edgePackage"] = "com.nullxoid.android.edge.testbuild"
    }
    sourceSets.named("main") { java.srcDir("../shared/src/main/java") }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies { testImplementation("junit:junit:4.13.2") }
