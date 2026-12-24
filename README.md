# Simple TV Launcher

**English** | [Русский](README.ru.md) | [Українська](README.ua.md)

A beautiful, fast home screen for any TV box or television running Android 6.0 or newer. Make it your own: tile size and placement, folders, font, animations, wallpapers or a live video background. The launcher shows the weather, starts a screensaver and turns the TV off on a timer, opens the right HDMI input and hides apps behind a PIN. No ads or recommendations, only what you chose yourself.

**Download:** [latest release](https://github.com/dns-25/Simple-TV-Launcher/releases/latest) · **Discussion (Russian):** [4PDA](https://4pda.to/forum/index.php?showtopic=1129772) · [How to Install](https://4pda.to/forum/index.php?showtopic=1129772&view=findpost&p=146117268) · [Known issues](https://4pda.to/forum/index.php?showtopic=1129772&view=findpost&p=146114485)

<img width="1920" height="1080" alt="photo_1_2026-11-20_23-49-09" src="https://github.com/user-attachments/assets/bdc50171-cd1f-4d2b-9eb2-0d3adc442961" />

<details>

<summary>More screenshots</summary>

<img width="1920" height="1080" alt="photo_2_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/55f39c73-cec2-42e0-9300-83f936d00d95" />
<img width="1920" height="1080" alt="photo_3_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/dd6abf04-b92a-4f22-80e2-b3933fec77cb" />
<img width="1920" height="1080" alt="photo_4_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/cbd59b69-8d66-411f-a8ce-77eab5dc9fac" />
<img width="1920" height="1080" alt="photo_5_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/b92c3e6d-cc80-463a-970e-f8d062f7575a" />
<img width="1920" height="1080" alt="photo_6_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/1f921875-2e83-44a5-94fa-093b2381037d" />
<img width="1920" height="1080" alt="photo_7_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/10f5dbf4-75b2-475e-ae87-c7f4a16534d4" />
<img width="1920" height="1080" alt="photo_8_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/62825014-bfab-4925-b096-0b91cf0dc675" />
<img width="1920" height="1080" alt="photo_9_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/ec2aaceb-6579-4fc5-a386-59ba31de55d1" />

<hr>

</details>

<details>
<summary><b>Features</b></summary>

**Free, lightweight and fast.** No channels, no recommendations, no extra services and no ads.

### Customization
- A configurable grid: banner or square-icon tiles, tile size from Auto to Huge, up to 15 square icons per row, grid position (top / center / bottom), fit-width or centered alignment, names and labels on the left / center / right, optionally no panel behind apps
- "Endless row" mode: all apps in a single row that scrolls sideways inside a motionless glass panel, with arrows showing that more apps are hidden on the left or right
- Move tiles around, sort them back alphabetically, hide apps from the home screen or independently from "All apps", move apps to the top of the list and give them custom names; batch hiding and moving to the top are supported
- Show or hide the date, the selected app name (with adjustable size), category labels, the weather widget and the top capsule buttons (search, input source, VPN, Bluetooth, network, "All apps", launcher and system settings)
- The bottom panel buttons can be moved to the top capsule
- Hold OK on a capsule icon to open Move/Hide (VPN and search also offer a provider picker). Choose Move, then use Left/Right and OK or Back to save. Bottom-panel buttons still move directly on hold. Launcher settings cannot be hidden. "Restore capsule icon order" resets the capsule layout in Home screen settings
- Font size (3 steps), three glass effect levels, optional glow around the selected tile, optional high-contrast text
- Optional cyclic navigation within a row, and cyclic vertical scrolling in settings, the "All apps" list and context menus
- The "All apps" menu with an app context menu (open, move to top, hide, rename, PIN protection, uninstall, app info) and an expandable hidden-apps section; apps can optionally open with a single press (hold for the menu)

### Backgrounds and colors
- Solid fills, gradients, images or video, with adjustable saturation, blur and dimming. The design of the whole launcher follows the chosen background
- Interface colors adapt to light wallpapers: darker glass with a black edge and a soft haze behind text ("Auto", "On" or "Off")
- Wallpaper downloads from the online [Wallhaven](https://wallhaven.cc) catalog with themes and sorting: set as background right away or just save
- Auto-change of the home screen wallpaper from a local folder or the online catalog at any interval from 5 seconds to months (under 5 minutes is not recommended for the online catalog because of the API limit); switch to the next image or keep the current one, limit how many downloads are stored and protect favorites from deletion

### Animations
- Several styles to choose from, on every screen: simple (on by default) or tvOS-style with glass and adjustable bounce. They can also be turned off

### Weather
The widget expands for long city names. The first line shows "Feels like −22 · Partly cloudy"; the city is on the second line. City selection is manual.

- Built-in forecast: current conditions, the coming hours and days, wind, humidity, pressure and precipitation
- Sources: MET Norway, 7Timer, Bright Sky; city search
- Metric, US and UK units

### Quick access
- VPN / DPI from the top panel, with a choice of client
- Voice search through a chosen app
- Input source switching
- Network indicator with a crossed-out icon when there is no internet access

### Parental control
- PIN protection for selected apps
- "Granny mode": locks the "All apps" menu, system and launcher settings, network settings and app menus against accidental changes

### System
- The Home button opens the launcher (requires accessibility) and returns the selection to the tile of the app you just left
- Autostart at boot, return to the home screen on wake, launch a chosen app at boot or on wake, switch to a chosen TV input (HDMI, AV) at boot or on wake; after a restart, switching to the input or bringing the launcher back can optionally be repeated if another HDMI device takes over the screen
- Can be forced as the default launcher via ADB or root

### Backup and languages
- Backups with a clear description of what each saved version contains, restore, and a reset to factory settings
- Russian, Ukrainian and English UI (follows the system language or can be chosen manually), 12/24-hour clock

<hr>

</details>

<details>
<summary><b><a id="how-to-install"></a>How to Install</b></summary>

The easiest way is to install the launcher straight from your smartphone over ADB, using **[atvTools](https://4pda.to/forum/index.php?showtopic=1116078)** or **[FastInstaller](https://4pda.to/forum/index.php?showtopic=1118973)** (the links lead to 4PDA, in Russian). No computer, USB stick or root needed.

> Why this way: if the apk is not installed over ADB (from a USB stick, for example), the system may switch accessibility off by itself, and the Home button and autostart stop working without it.

### What you need
- An Android TV / Google TV television or box and a smartphone **on the same Wi-Fi network** (the TV may be wired to the same router)
- atvTools or FastInstaller on the smartphone
- **VPN turned off** on both the smartphone and the TV or box, otherwise atvTools / FastInstaller will not find the TV
- The apk from [Releases](https://github.com/dns-25/Simple-TV-Launcher/releases/latest), downloaded to the smartphone.

### Step 1. Enable debugging on the TV
1. Open **Settings** → **Device Preferences** → **About** (on Google TV: **Settings** → **System** → **About**).
2. Press **Build** (**Android TV OS build**) 7 times, until the TV says you are a developer.
3. Go back, open **Developer options** and turn on **USB debugging**. If there is a separate **Network debugging** item, turn it on too.

Menu names differ a little between firmwares.

### Step 2. Find the TV's IP address
**Settings** → **Network & Internet** → your connection. You need an address like `192.168.1.25`.

### Step 3. Connect from the smartphone
1. Start atvTools or FastInstaller.
2. Enter the TV's IP address and connect (the app may also find the TV by itself).
3. The TV shows **"Allow USB debugging?"**. Tick **"Always allow from this computer"** and press **OK**.

### Step 4. Install the apk
- **atvTools:** open the **Install** tab, choose the downloaded apk and wait for the installation to finish.
- **FastInstaller:** choose apk installation, pick the downloaded file and wait for the installation to finish.

### Step 5. Set up the launcher
1. Start **Simple TV Launcher** on the TV (it appears in the app list).
2. Grant accessibility access: press the notice in the launcher → **Open "Accessibility"** → turn on **Simple TV Launcher**. It is needed for the Home button, autostart at boot and the sleep timer.
3. Check these items in **Launcher settings** → **System settings**:
   - **Home button opens Simple TV Launcher**
   - **Start the launcher when the device turns on**

Before turning everything on, read [Known issues](#known-issues): on some devices it is better not to enable Home button interception.

### Step 6 (optional). Make the launcher the default
Try the normal way first: **System settings** → **Change the default launcher**.

If your device offers no such choice, run this in the atvTools shell:

```
cmd package set-home-activity com.simpletvlauncher/.MainActivity
```

### Step 7 (optional). Disable the stock launcher
This gets rid of remote control lag, but do it only after Simple TV Launcher is installed and runs. Keep debugging enabled afterwards: you need it to undo this.

| System | Disable | Restore |
| --- | --- | --- |
| Android TV | `pm disable-user --user 0 com.google.android.tvlauncher` | `pm enable com.google.android.tvlauncher` |
| Google TV | `pm disable-user --user 0 com.google.android.apps.tv.launcherx` | `pm enable com.google.android.apps.tv.launcherx` |

Press Home. If Simple TV Launcher opens, you are done. If the screen stays black, restore the stock launcher with the command from the table.

### Other ways to install
- **From a computer:** ADB App Control, or `adb install SimpleTVLauncher.apk` (use the name of the file you downloaded). Run the commands from steps 6 and 7 with `adb shell` in front.
- **From a USB stick or a file manager:** works, but the system may switch accessibility off.

### Updating
Install the new apk over the old one in any of these ways; your settings are kept. To check for a new version: **System settings** → **Check for updates**.

<hr>

</details>

<details>
<summary><b><a id="known-issues"></a>Known issues</b></summary>

### 1. Remote control lag and "stuck" buttons
On some devices, after accessibility access is granted and Home button handling is on, the remote lags and its buttons "stick" in every app. This is not specific to Simple TV Launcher but to how Android TV works: for Home to open our launcher, the service has to intercept key presses in all apps. Even powerful devices can stutter because of that (the author saw it on a Philips 50PUS8506/60).

**What to do**

If your stock launcher is already disabled, turn off **Home button opens Simple TV Launcher**. Autostart at boot keeps working (it is a separate option) and the lag goes away.

If the stock launcher is enabled, you can carefully disable it (the "Android TV Home" process) and see how it goes. Do it over ADB only, see [step 7](#step-7-optional-disable-the-stock-launcher). Press Home afterwards: if Simple TV Launcher opens even without accessibility, great, leave it that way. If you get an endless black screen (seen on TCL televisions), enable the stock launcher again.

If you don't want to disable the stock launcher, keep the option on and live with the occasional lag. Disabling it is nothing dangerous: a factory reset brings it back. Also, many devices have no lag at all: the author sees none on a RockTek box or a Xiaomi TV.

### 2. Volume changes only one step per press
On some devices holding the volume button no longer works: each press changes the volume by one step. This is another Android limitation, caused either by granting accessibility access at all or by Home button interception; which of the two is still to be confirmed.

**What to do**

- **TV box:** disable the stock launcher (see [step 7](#step-7-optional-disable-the-stock-launcher)) and don't grant the app accessibility access at all.
- **Television:** still grant accessibility for autostart, but keep Home button interception off if you can disable the stock launcher.

**Help wanted:** if you have this problem, turn off **Home button opens Simple TV Launcher** while keeping accessibility granted, and try holding the volume button. If it still fails, revoke accessibility for the launcher and try again. Please report which step helped and your device model in [Issues](https://github.com/dns-25/Simple-TV-Launcher/issues) or on [4PDA](https://4pda.to/forum/index.php?showtopic=1129772).

### 3. Can't change the Google account
On Google TV 14, disabling the stock launcher may leave you unable to add, remove or switch Google accounts. Other launchers have the same problem: in Google TV 14 the account picker is built into the stock launcher.

**What to do**

- **Option 1:** keep the stock launcher enabled and open ours through accessibility. Issues 1 and 2 may then appear.
- **Option 2:** install [MicroG](https://4pda.to/forum/index.php?showtopic=724118), a third-party implementation of Google Play services that does not depend on the stock launcher.

### 4. Accessibility switches itself off
This happens when the apk was not installed over ADB. Reinstall with atvTools or FastInstaller as described above.

### 5. The video background breaks up or freezes
Seen on some televisions (Xiaomi Mi TV A2 4K, for example). In the **Design** settings turn on **Use direct video output (if the background breaks)**.

### 6. Another HDMI device takes over the screen after a restart
A box connected over HDMI with CEC enabled may grab the screen after the TV has started. In **System settings** enable **Bring the launcher back after a restart** or **Switch again after a restart**.

### 7. Error when switching HDMI on HyperOS (Xiaomi)
Version 2.1 switches ports on Xiaomi TVs with the same call as the per-port HDMI apps (the launcher's own input menu appears when the system one cannot be opened). It has not been verified on real HyperOS hardware yet. If the error is still there, please report your TV model in [Issues](https://github.com/dns-25/Simple-TV-Launcher/issues).

### 8. Volume changes by 2 steps per press (TCL, Android 11)
On some TCL televisions the volume jumps by two steps per press while the accessibility service is on (the system handles the key twice when a service filters key events). In **System settings** turn on **Fix the double volume step**. If that does not help, turn the accessibility service off: the Home button will still open the launcher if Simple TV Launcher is the default one. The **Home button opens Simple TV Launcher** switch works independently of the autostart option.

<hr>

</details>

<details>
<summary><b>Wallpapers</b></summary>

A [wallpaper pack on Google Drive](https://drive.google.com/file/d/1ou_BwechTGbiR9tA5E9WUOuZsPeq6Zew/) for the home screen. Their color and texture shape the look of the whole launcher, so try them together with blur, dimming and saturation. Video backgrounds can be found, for example, [here](https://ihaqdonate.com/resources/backgrounds); converting them to mp4 keeps them small and makes sure the launcher picks them up. Just put wallpapers and video backgrounds into internal storage and the app will find them.

<hr>

</details>

<details>
<summary><b>Build</b></summary>

Requires Android Studio (or JDK 17+ and the Android SDK) and Gradle 9.x.

```
gradle assembleRelease
```

Without `keystore.properties` the apk is signed with the debug key. To sign with your own key, create `keystore.properties` in the project root:

```
storeFile=path/to/key.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Never commit this file or any `.jks` file (they are listed in `.gitignore`).

Tested on RockTek G2, Mecool KM2 Deluxe, Xiaomi TV A Pro 2026, Philips 50PUS8506/60. minSdk 23 (Android 6.0+).

<hr>

</details>

<details>
<summary><b>Online video backgrounds</b></summary>

The list of video links comes from the manifests of the [Aerial Views](https://github.com/theothernt/AerialViews) project (none of its code is used). The videos are by Apple, [Robin Fourcade](https://github.com/RobinFrcd/AerialShots) and [Jetson Creative](https://github.com/glouel/AerialCommunity); they belong to their authors, are downloaded from the authors' own servers and are not covered by this project's license. The launcher identifies itself to those servers by name.

<hr>

</details>

<details>
<summary><b>License</b></summary>

MIT, see [LICENSE](LICENSE).

MIT License

Copyright (c) 2026 dns-25

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

<hr>

</details>
