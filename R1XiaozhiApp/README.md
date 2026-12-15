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

## Wake phrase (optional)

The app listens for "trợ lý ơi" with [Vosk](https://alphacephei.com/vosk/) while idle. It needs the
small Vietnamese model, which is not part of this repository:

    curl -LO https://alphacephei.com/vosk/models/vosk-model-small-vn-0.4.zip
    unzip vosk-model-small-vn-0.4.zip
    adb push vosk-model-small-vn-0.4 /data/local/tmp/vosk-model

Without the model the app starts normally and only the button works. Settings (any of them, over adb):

    adb shell am start -n com.phicomm.r1.xiaozhi/.MainActivity --es wake_phrase "trợ lý ơi" --ef wake_conf 0.9

`wake_phrase ""` turns it off. Lower `wake_conf` makes it answer more easily and also more often by mistake.
The idle listener uses about a third of one CPU core and 110 MB of RAM on the R1.

## Use

Say the wake phrase, or press the button on top of the speaker, and talk after the beep. The conversation continues until
15 seconds of silence. Press again to stop listening, or to interrupt a reply.

Without pressing the button (testing, automation):

    adb shell am start -n com.phicomm.r1.xiaozhi/.MainActivity --ez wake true

Add `--es test_wav /data/local/tmp/q.wav` (16 kHz mono WAV) to send a file instead of the microphone.

Log: `adb logcat | grep R1Xiaozhi`

## Not implemented

LED ring, echo cancelling (the microphone is muted while a reply plays).
