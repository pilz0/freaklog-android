#!/bin/bash -eu
# Compiles FreakQuery and its fuzz target without Gradle or the Android SDK.

/opt/kotlinc/bin/kotlinc -jvm-target 17 -nowarn -include-runtime \
    -cp "$JAZZER_API_PATH:/opt/org-json.jar" \
    -d "$OUT/freakquery-fuzzer.jar" \
    freakquery-android/src/main/java .clusterfuzzlite/*.kt
cp /opt/org-json.jar "$OUT/"

cat >"$OUT/FreakQueryFuzzer" <<'EOF'
#!/bin/bash
# LLVMFuzzerTestOneInput: marks this wrapper as a fuzz target for ClusterFuzzLite.
this_dir=$(dirname "$0")
LD_LIBRARY_PATH="$JVM_LD_LIBRARY_PATH:$this_dir" \
  "$this_dir/jazzer_driver" --agent_path="$this_dir/jazzer_agent_deploy.jar" \
  --cp="$this_dir/freakquery-fuzzer.jar:$this_dir/org-json.jar" \
  --target_class=foo.pilz.freaklog.fuzz.FreakQueryFuzzer \
  --jvm_args="-Xmx2048m" "$@"
EOF
chmod +x "$OUT/FreakQueryFuzzer"
