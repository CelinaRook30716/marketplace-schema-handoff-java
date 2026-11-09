#!/usr/bin/env sh
set -eu
mkdir -p out
javac -d out $(find src/main/java src/test/java -name '*.java')
java -cp out marketplace.MarketplaceHandoffApplication
