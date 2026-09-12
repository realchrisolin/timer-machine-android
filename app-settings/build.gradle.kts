plugins {
    alias(libs.plugins.convention.android.library)
    alias(libs.plugins.convention.hilt)
}

android {
    namespace = "xyz.aprildown.timer.app.settings"
}

dependencies {
    implementation(projects.appBase)
    implementation(projects.componentKey)
    implementation(projects.componentSettings)
    implementation(projects.componentTts)

    implementation(libs.androidx.preference)

    implementation(libs.fastAdapter.core)

    implementation(libs.materialDialog.core)
    implementation(libs.materialDialog.common)
    implementation(libs.permission)

}
