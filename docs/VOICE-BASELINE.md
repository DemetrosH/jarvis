# Android voice baseline and Liquid feasibility test

The Android app on this branch keeps the behavior of upstream [7c06c99](https://github.com/judejulius/jarvis/commit/7c06c99156a6bffe18a5e35f6b3e06a912b4e885). The separate host experiment below has no access to phone controls.

## Run the Android baseline

Use an ARM64 phone. The [upstream CI run](https://github.com/judejulius/jarvis/actions/runs/48302047187) produced a debug build. If the artifact has expired, rebuild with JDK 21, Android SDK 35, build tools 34, an NDK, CMake and ANDROID_NDK_HOME configured.

```sh
bash scripts/build-llama-android.sh arm64-v8a
./gradlew assembleDebug
python3 scripts/check-apk-abis.py debug
unzip -l app/build/outputs/apk/debug/app-arm64-v8a-debug.apk | grep libllama_server.so
```

Choose **app-arm64-v8a-debug.apk**. Different debug signing keys cannot update one another. Keep using the same signing key if you want to preserve app data across builds. Treat this as a development build.

1. On Wi-Fi, finish the assistant setup. Download wake detection, English recognition, Kokoro speech and the on-device Qwen model (roughly 1.2 GB total download). Set Assistant → AI mode → Offline. No cloud keys are needed.
2. Allow microphone use for voice testing. Leave contacts and calling off. Accessibility lets Jarvis inspect and interact with other apps. Enable it only for the control tests and close sensitive apps first.
3. After setup, disable Wi-Fi and mobile data. Use Bluetooth separately for the headset run. Start with the screen awake. Record the Android and One UI versions, battery level, audio route and build.
4. For each row do one cold trial and five warm trials. Time from the last spoken word to the first audible reply or visible action. Record mistakes separately. A quick response from a built-in command says little about model speed.

| Test | Spoken input | Check |
|---|---|---|
| Wake and recognition | Hey Jarvis, what time is it? | One wake, correct time |
| Built-in action | Hey Jarvis, open Calculator | Correct app, no other action |
| Local model | Explain why ice floats in one short sentence | Relevant spoken answer without internet |
| Context | Now explain it to a six-year-old | Same subject, simpler answer |
| Interrupt | Ask for a long story, then say stop | Speech stops without starting another task |
| App interaction | With Calculator cleared, ask it to enter 27 plus 15 and tap equals | Verify 42 on screen, not just a spoken answer |

Repeat with earbuds and the phone in a pocket. Verify the actual microphone route separately from playback. Record missed wakes, median warm latency, any manual taps, heat and battery change over equal test intervals. Avoid storing real screen contents, contact names or voice recordings in public issues.

## Test a single Liquid voice model on a workstation

This synthetic test uses the [Liquid GGUF model and matching audio projector](https://huggingface.co/LiquidAI/LFM3-Audio-2B-GGUF) and [llama.cpp b12099](https://github.com/ggml-org/llama.cpp/tree/b12099), the revision used by this app. Use Python with websockets 16, FFmpeg built with flite and a Linux llama-server. Download the two files named below. In a private working directory, start the server and keep it running.

```sh
llama-server -m LFM3-Audio-2B-Q4_K_M.gguf -mm mmproj-LFM3-Audio-2B-Q8_0.gguf \
  --host "$PWD/voice.sock" -c 4096 -np 1 -t 3 --no-webui
```

In another terminal, from the repository root, run the following with the absolute socket path.

```sh
python scripts/probe-liquid.py /path/to/voice.sock --wav reply.wav
```

The script sends synthetic speech asking for 50% volume, checks for one matching function call, returns a simulated result and checks that the model emits audio afterwards. Listen to the WAV to assess intelligibility. The test never changes volume. It measures neither Android latency nor microphone quality.

## Integration boundary

Jarvis uses a private Unix socket and a per-launch API key. Its built-in configuration selects Qwen and supplies no audio projector. The Android app sends text to the agent after recognition and synthesizes replies separately. Enabling Liquid requires a model and projector selector, a realtime WebSocket client over the same authenticated private transport, PCM resampling at the negotiated rates, turn cancellation and validated calls through the existing action and confirmation checks. Keep the current wake detector for idle operation. Compare the same tasks on the same device before selecting a default.

### Observed host result

With llama.cpp b12099 on Linux x86-64, the synthetic request “Please set the volume to fifty percent” produced `set_volume({"volume":50})`. After the simulated response the model returned “The volume has been set to fifty percent.” and 2.56 seconds of audio. This duration is the length of the recording. One successful trial does not establish reliability or interactive speed.

The ARM64 build contains the realtime endpoint and Liquid audio support in the native executable. The stock Kotlin client still uses the text path. Phone measurements and earbud routing remain unverified.
