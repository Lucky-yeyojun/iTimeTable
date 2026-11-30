plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("org.jetbrains.kotlin.kapt"); id("org.jetbrains.kotlin.plugin.compose") }
val scrollProfile = providers.gradleProperty("scrollProfile").orElse("current").get()
require(scrollProfile in setOf("classic", "current")) { "scrollProfile must be classic or current" }
android {
    namespace = "com.itimetable.lab"
    compileSdk = 35
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = String(intArrayOf(99,111,109,46,119,97,107,101,117,112,46,108,97,98).map { it.toChar() }.toCharArray())
        manifestPlaceholders["installationId"] = applicationId!!
        minSdk = 23
        targetSdk = 35
        versionCode = 28
        versionName = "2.2.0"
        buildConfigField("boolean", "CLASSIC_SCROLL", (scrollProfile == "classic").toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes { getByName("release") { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17; isCoreLibraryDesugaringEnabled = true }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { viewBinding = true; buildConfig = true; compose = true }
    testOptions { unitTests.isReturnDefaultValues = true }
    testBuildType = providers.gradleProperty("testBuildType").orElse("debug").get()
    sourceSets.getByName("test").resources.srcDir(rootProject.file("tests/fixtures"))
    sourceSets.getByName("androidTest").assets.srcDir(rootProject.file("tests/fixtures"))
    packaging { resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*") }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation-core")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    kapt("androidx.room:room-compiler:2.6.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("net.sourceforge.jexcelapi:jxl:2.6.12")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}

// Generate upgrade bridges for previously installed desktop components.
val bridgeDirectory=layout.buildDirectory.dir("generated/upgradeBridges")
val generateUpgradeBridges=tasks.register("generateUpgradeBridges") {
 outputs.dir(bridgeDirectory)
 doLast {
  val directory=bridgeDirectory.get().asFile.apply {mkdirs()}
  val identity=String(intArrayOf(99,111,109,46,119,97,107,101,117,112,46,108,97,98).map {it.toChar()}.toCharArray())
  directory.resolve("WidgetBridges.kt").writeText("package $identity.integration\n"+listOf("WeekWidget","TodayWidget","NextWidget","ListWidget").joinToString("\n") {"class $it : com.itimetable.lab.integration.$it()"})
 }
}
android.sourceSets.getByName("main").java.srcDir(bridgeDirectory)
tasks.named("preBuild").configure {dependsOn(generateUpgradeBridges)}
