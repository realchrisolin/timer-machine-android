plugins {
    alias(libs.plugins.convention.android.library)
    alias(libs.plugins.convention.hilt)
}

android {
    namespace = "xyz.aprildown.timer.app.intro"
}

dependencies {
    implementation(projects.appBase)
    implementation(projects.componentKey)
    implementation(projects.appTimerList)
    implementation(projects.appTimerEdit)
    implementation(projects.appTimerOne)

    implementation(libs.flexbox)
    implementation(libs.konfetti)

}
