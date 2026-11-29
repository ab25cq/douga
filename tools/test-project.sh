#!/bin/zsh
set -eu
cd "${0:A:h:h}"
JAVA_BIN="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}/bin"
ANDROID_JAR="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platforms/android-36/android.jar"
mkdir -p build/tests
"$JAVA_BIN/javac" -encoding UTF-8 -cp "$ANDROID_JAR" -d build/tests \
    app/src/main/java/com/ab25cq/douga/Project.java tests/ProjectTest.java
"$JAVA_BIN/java" -cp "build/tests:$ANDROID_JAR" com.ab25cq.douga.ProjectTest
