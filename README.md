# TV Link 1.2

[Download tv.apk](https://tin65924.github.io/tv/tv.apk) · [TV download page](https://tin65924.github.io/tv/) · [Version 1.2 and checksum](https://github.com/Tin65924/tv/releases/tag/v1.2)

TV Link adds a temporary laptop remote, an app launcher and a diagnostic panel for older TVs running Android 4.4 or later. You can also use the TV's directional remote to run diagnostics without a laptop.

## On the TV

1. Open **tin65924.github.io/tv/** in the TV browser. Select **Download APK** and open **tv.apk** from Downloads. If the browser cannot open the site securely, download the file on a computer and copy it to a USB flash drive. Your TV must support APK installation. Stop if the installer blocks the app or the file cannot be verified.
2. Open **TV Link**. Select **Test YouTube connection**. This makes a secure request to the YouTube connectivity endpoint. **Reachable** means the endpoint responded. Video playback depends on the player and the service.
3. **TLS 1.2 retry worked** means the initial request failed and retrying with TLS 1.2 succeeded. This changes only the diagnostic request. If a TLS error persists, check the TV clock. For **DNS failed**, check the network. **YouTube app info** opens the app details or the system app list where available.

## Optional laptop remote

Use trusted private Wi-Fi with both devices on the same IPv4 subnet. The local connection uses unencrypted HTTP. Anyone able to observe that traffic could see the code, app names, diagnostics, TV Link preview or session credentials. Never expose port 8844 to the internet.

1. Choose **Start pairing** and approve **Enable** on the TV. Open the displayed HTTP address in a modern laptop browser. Enter the eight digits there. Keep this code private.
2. Keep the tab visible for status updates every two seconds. The preview refreshes after focus or test changes and about every 12 seconds when idle. It covers TV Link's own buttons. Move the mouse or click there. The view stops when TV Link leaves the screen. Other apps and Android menus require the physical remote.
3. Choose an app and select **Open app**. The launcher lists up to 100 apps that Android exposes to TV Link. Select **TV Link** to return. Media buttons go to the current player, which may ignore them. TV hardware volume controls may be independent of Android media volume.
4. Press **Back** in TV Link, select **Disconnect**, or use the app's stop notification. One session lasts up to five minutes from setup. Five invalid codes, screen off or around 35 seconds without browser contact also stop the session.

The app checks memory, free internal storage, clock, Wi-Fi signal when available, audio status and a recognized YouTube app version. It keeps ten recent actions and changes in memory while paired. It uses network, Wi-Fi status and foreground service permissions. It does not install other apps, capture text entry, mirror other applications, expose a shell or start at boot.

## Resource use

- TV Link renders its own view into one reusable 512 × 288 RGB565 buffer at 16:9, down from 640 × 360. That reduces the pixel buffer from 450 KiB to 288 KiB. If Android signals low memory, the next render uses 384 × 216. The app also uses memory for its interface, diagnostics, encoding and networking.
- A worker encodes one JPEG at a time. The browser receives the JPEG bytes only when it needs a different frame. The app releases the buffer on focus loss or when the browser stops requesting previews.
- The TV and remote share device readings. The app samples status roughly every three seconds while paired or five seconds while idle, and reads storage at most once per 30 seconds.

## Release verification

The APK is 45,520 bytes. Its SHA-256 is `3274c9bc6fb30c1be6247d6b13f8c8779793b7e289f928c2aa49862e7b6ef6ef`.

Compiled against API 19 and signed with Android v1, v2 and v3 signatures. The desktop tests cover controls, simulated pointer requests, app selection and session shutdown. The signed APK installed and launched in an Android 4.4.2 ARM emulator configured for 512 MB. The directional buttons selected the connectivity check and the HTTPS test returned Reachable. A separate test build simulated Ethernet to check session behavior. Wi-Fi, firmware support, media buttons and YouTube playback still need verification on physical TVs.

## Build your own copy

Use PowerShell 7, JDK 17–23, Android SDK Platform 19 and Android SDK Build Tools 35.0.0. Use your own private signing key with alias **tvlink**. Keep the keystore outside this repository and supply its password through the TVLINK_PASS environment variable for this process. A build signed with a different key cannot update the published app.

```powershell
./build.ps1 -AndroidJar "$env:ANDROID_HOME/platforms/android-19/android.jar" -BuildTools "$env:ANDROID_HOME/build-tools/35.0.0" -KeyStore "../tvlink.p12" -Output "../out/tv.apk"
```

For the desktop test, replace PRIVATE_IPV4 with the test computer's own private address on a trusted /24 subnet. The test binds an ephemeral port only for its duration.

```powershell
javac -encoding UTF-8 -d ../classes src/net/tvlink/local/LocalLink.java src/net/tvlink/local/PanelScript.java tests/LocalLinkTest.java
java -cp ../classes net.tvlink.local.LocalLinkTest PRIVATE_IPV4
```
