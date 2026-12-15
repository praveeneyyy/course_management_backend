#!/usr/bin/env bash
set -euo pipefail
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export JAVA_HOME="$PWD/.jdk"
mkdir -p "$JAVA_HOME"
curl -fsSL --retry 3 https://corretto.aws/downloads/latest/amazon-corretto-17-x64-linux-jdk.tar.gz | tar -xz -C "$JAVA_HOME" --strip-components=1
version=3.9.9
curl -fsSL --retry 3 "https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/$version/apache-maven-$version-bin.tar.gz" | tar -xz -C "$work"
"$work/apache-maven-$version/bin/mvn" -B -ntp clean package
