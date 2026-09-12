plugins {
    alias(libs.plugins.convention.android.library)
    alias(libs.plugins.convention.hilt)
}

android {
    namespace = "xyz.aprildown.timer.app.timer.run"
}

dependencies {
    implementation(projects.data)
    implementation(projects.appBase)
    implementation(projects.componentTts)

    implementation(libs.androidx.media)

}
