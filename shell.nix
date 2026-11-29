{ pkgs ? import <nixpkgs> {} }:

pkgs.mkShell {
  packages = with pkgs; [
    jdk21
    android-tools
    gradle
    curl
    unzip
    python3
  ];

  shellHook = ''
    export JAVA_HOME="${pkgs.jdk21}"
    export ANDROID_HOME="$PWD/.agent/android-sdk"
    export ANDROID_SDK_ROOT="$ANDROID_HOME"
    export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
    echo "Firefox-AndroidTV dev shell ready (JDK 21, adb, gradle)."
    echo "ANDROID_HOME=$ANDROID_HOME"
    if [ ! -d "$ANDROID_HOME/platforms/android-37.2" ]; then
      echo "Run ./scripts/setup-android-sdk.sh once to download Android SDK 37.2."
    fi
  '';
}
