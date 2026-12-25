# TV Link

[Download the Android APK](https://github.com/Tin65924/tv/releases/download/v1.0/tv.apk) · [TV-friendly download page](https://tin65924.github.io/tv/) · [Release and checksum](https://github.com/Tin65924/tv/releases/tag/v1.0)

TV Link helps you troubleshoot YouTube on an older Android TV with a directional remote. It shows available memory, free internal storage, the TV clock, Android version, processor architecture and the version of a recognized YouTube app. It also offers a local, temporary connection to a laptop browser.

## Start on the TV

1. Open **tin65924.github.io/tv/** on the TV and choose **Download APK**. Open **tv.apk** in Downloads or a file manager. If the TV browser cannot load GitHub securely, download the file on a computer and use a USB flash drive. Some TVs only support media playback over USB or block installation.
2. Review the installer on the TV. This independent app requests Internet and network status permissions. No developer menu is needed. If the TV has a temporary setting for installing apps from outside its store, restore its original setting after installation. Keep security warnings in place if you cannot verify the file.
3. Launch **TV Link**. Select **Test YouTube connection** to check whether the TV can make a secure request to YouTube. **Reachable** means the test URL responded. It does not guarantee that any particular app or video works.
4. Open **YouTube app info** to check the installed app. On versions with a cache option, clear only the cache if you want to preserve sign-in and preferences. If no supported package is detected, TV Link tries to open the system app list. Firmware can omit these screens.

## Pair a laptop

Use a trusted private home network. Both devices must be able to reach each other on the same IPv4 subnet.

1. On the TV, select **Start pairing** and leave TV Link open.
2. On the laptop, type the full local HTTP address shown on the TV, including port 8844, in a browser. Type the eight digits on the laptop, without spaces. Keep that code private.
3. Review the TV status and choose a shortcut. Supported actions open YouTube, its Android app information, the YouTube website, Wi-Fi settings or date and time settings. Opening another screen ends the session. Use the physical remote to make changes on that screen.
4. Press **Back** to end pairing at any time. You can use the same shortcuts on the TV if pairing fails. A private laptop hotspot can help if a router isolates devices.

## Limits and privacy

- This is a diagnostic tool. It cannot mirror the TV, press buttons in other apps, install software, change system settings silently or repair discontinued YouTube services.
- The connection uses local HTTP without encryption. Use it only on a network you trust. Do not forward the port. A person who can observe traffic could see the status, code or session data. Each session lasts up to five minutes, accepts one paired client and ends after five incorrect codes or whenever TV Link loses the foreground.
- No account, analytics, cloud relay, background service, storage access, accessibility service or boot receiver. The optional connection test contacts https://www.youtube.com/generate_204 with normal certificate verification. Opening the website or app uses that service's own connection.
- If the connection test reports a TLS error, check the TV clock. Older Android certificate stores and browser engines may no longer work with some sites. Do not ignore certificate warnings.

## Verification

Built against Android 4.4 (API 19) with Android SDK Build Tools 35.0.0. The APK uses v1, v2 and v3 signatures. The Java networking component was tested on a private network, including the status page, all five screen requests, disconnect and failed pairing. Installation and the Android menu actions still need verification on a physical TV. Support varies with the manufacturer's firmware.

APK SHA-256 for version 1.0

`892b91f77ecc77f60256e1c24fe7b332a43730f7eac6377b30c815567b092a14`

## Build your own copy

Use PowerShell 7, JDK 17–23, Android SDK Platform 19 and Android SDK Build Tools 35.0.0. Use your own private signing key with alias **tvlink**. Keep the keystore outside this repository and supply its password through the TVLINK_PASS environment variable for this process. A build signed with a different key cannot update the published app.

```powershell
./build.ps1 -AndroidJar "$env:ANDROID_HOME/platforms/android-19/android.jar" -BuildTools "$env:ANDROID_HOME/build-tools/35.0.0" -KeyStore "../tvlink.p12" -Output "../out/tv.apk"
```

For the desktop test, replace PRIVATE_IPV4 with the test computer's own private address on a trusted /24 subnet. The test binds an ephemeral port only for its duration.

```powershell
javac -encoding UTF-8 -d ../classes src/net/tvlink/local/LocalLink.java tests/LocalLinkTest.java
java -cp ../classes net.tvlink.local.LocalLinkTest PRIVATE_IPV4
```
