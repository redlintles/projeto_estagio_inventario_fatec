plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("org.jetbrains.kotlin.plugin.compose") }
android {
 namespace = "br.edu.fatec.patrimonio"
 compileSdk = 35
 defaultConfig { applicationId = "br.edu.fatec.patrimonio"; minSdk = 26; targetSdk = 35; versionCode = 8; versionName = "1.5.0"; testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
 buildFeatures { compose = true; buildConfig = true }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget = "17" }
 buildTypes { getByName("debug") { manifestPlaceholders["cleartext"] = "true" }; getByName("release") { manifestPlaceholders["cleartext"] = "true"; isMinifyEnabled = false } }
}
dependencies {
 implementation(platform("androidx.compose:compose-bom:2024.12.01"))
 implementation("androidx.activity:activity-compose:1.10.1")
 implementation("androidx.compose.material3:material3")
 implementation("androidx.compose.material:material-icons-core")
 implementation("androidx.compose.ui:ui-tooling-preview")
 debugImplementation("androidx.compose.ui:ui-tooling")
 implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
 implementation("androidx.work:work-runtime-ktx:2.10.1")
 implementation("androidx.camera:camera-camera2:1.4.2")
 implementation("androidx.camera:camera-lifecycle:1.4.2")
 implementation("androidx.camera:camera-view:1.4.2")
 implementation("com.google.mlkit:barcode-scanning:17.3.0")
 implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
 testImplementation("junit:junit:4.13.2")
 androidTestImplementation("androidx.work:work-testing:2.10.1")
 androidTestImplementation("androidx.test:runner:1.6.2")
 androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
