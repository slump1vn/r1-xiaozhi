# R1 Xiaozhi

Voice client for the Phicomm R1 (Android 5.1) talking to a self-hosted
[xiaozhi-esp32-server](https://github.com/xinnan-tech/xiaozhi-esp32-server) (tested with 0.9.8).
No cloud account or internet access is needed.

The other documents in this repository describe the previous version of the app and no longer apply.

## Build

JDK 17 and Android SDK 34. Put `sdk.dir=...` in `local.properties`, then:

    ./gradlew assembleDebug

## Install and configure

    adb connect R1_IP:5555
    adb push app/build/outputs/apk/debug/app-debug.apk /data/local/tmp/r1x.apk
    adb shell /system/bin/pm install -r /data/local/tmp/r1x.apk
    adb shell am start -n com.phicomm.r1.xiaozhi/.MainActivity --es ota_url http://SERVER_IP:8003/xiaozhi/ota/

## Use

Press the button on top of the speaker and talk after the beep. The conversation continues until
15 seconds of silence. Press again to stop listening, or to interrupt a reply.

Without pressing the button (testing, automation):

    adb shell am start -n com.phicomm.r1.xiaozhi/.MainActivity --ez wake true

Add `--es test_wav /data/local/tmp/q.wav` (16 kHz mono WAV) to send a file instead of the microphone.

Log: `adb logcat | grep R1Xiaozhi`

## Not implemented

Wake word, LED ring, echo cancelling (the microphone is muted while a reply plays).
