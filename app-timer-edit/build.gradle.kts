plugins {
    alias(libs.plugins.convention.android.library)
    alias(libs.plugins.convention.hilt)
}

android {
    namespace = "xyz.aprildown.timer.app.timer.edit"
}

dependencies {
    implementation(projects.appBase)
    implementation(projects.componentKey)

    implementation(libs.fastAdapter.core)

    implementation(libs.flexbox)
    implementation(libs.materialPopupMenu)
    implementation(libs.ultimateRingtonePicker)
    implementation(libs.twoWayNestedScrollView)
}
