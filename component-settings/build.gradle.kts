plugins {
    alias(libs.plugins.convention.android.library)
}

android {
    namespace = "xyz.aprildown.timer.component.settings"
}

dependencies {
    implementation(projects.appBase)
    implementation(projects.componentKey)
}
