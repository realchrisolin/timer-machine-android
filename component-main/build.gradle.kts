plugins {
    alias(libs.plugins.convention.android.library)
}

android {
    namespace = "xyz.aprildown.timer.workshop"
}

dependencies {
    implementation(projects.appBase)

    implementation(libs.androidx.preference)

    implementation(libs.fastAdapter.core)
    implementation(libs.fastAdapter.binding)

}
