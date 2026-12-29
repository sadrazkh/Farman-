# source this in Git Bash before building
export JAVA_HOME='D:\AndroidDev\jdk17'
export ANDROID_HOME='D:\AndroidDev\sdk' ANDROID_SDK_ROOT='D:\AndroidDev\sdk'
export ANDROID_AVD_HOME='D:\AndroidDev\avd'
export GRADLE_USER_HOME='D:\AndroidDev\gradle-home'
export RUSTUP_HOME='D:\AndroidDev\rustup' CARGO_HOME='D:\AndroidDev\cargo'
export ANDROID_NDK_HOME='D:\AndroidDev\sdk\ndk\27.2.12479018'
export PATH="/d/AndroidDev/jdk17/bin:/d/AndroidDev/gradle-8.11.1/bin:/d/AndroidDev/cargo/bin:/d/AndroidDev/sdk/platform-tools:/d/AndroidDev/sdk/emulator:$PATH"
# other emulators or phones may be attached; tests and installs go only to this one
export ANDROID_SERIAL="${ANDROID_SERIAL:-emulator-5554}"
