plugins {
    alias(libs.plugins.convention.android.library)
    alias(libs.plugins.convention.hilt)
}

android {
    namespace = "xyz.aprildown.timer.app.timer.one"
}

dependencies {
    implementation(projects.appBase)
    implementation(projects.componentKey)
    implementation(projects.componentSettings)

    implementation(libs.androidx.dynamicAnimation)

    implementation(libs.fastAdapter.core)

    implementation(libs.chromeMenu)
    implementation(libs.flexbox)
    implementation(libs.materialPopupMenu)

}
