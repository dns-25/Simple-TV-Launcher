# Simple TV Launcher

**English** | [Русский](README.ru.md) | [Українська](README.ua.md) | [Tiếng Việt](README.vi.md)

A lightweight tvOS-style Android TV launcher with a frosted-glass look: app tiles, weather, quick settings. No AndroidX.

**Current source version: 2.0.** Interface languages: Russian, English, Ukrainian and Vietnamese.

<img width="1920" height="1080" alt="photo_1_2026-11-20_23-49-09" src="https://github.com/user-attachments/assets/bdc50171-cd1f-4d2b-9eb2-0d3adc442961" />
<img width="1920" height="1080" alt="photo_2_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/55f39c73-cec2-42e0-9300-83f936d00d95" />

<details>

<summary>More screenshots</summary>

<img width="1920" height="1080" alt="photo_3_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/dd6abf04-b92a-4f22-80e2-b3933fec77cb" />
<img width="1920" height="1080" alt="photo_4_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/cbd59b69-8d66-411f-a8ce-77eab5dc9fac" />
<img width="1920" height="1080" alt="photo_5_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/b92c3e6d-cc80-463a-970e-f8d062f7575a" />
<img width="1920" height="1080" alt="photo_6_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/1f921875-2e83-44a5-94fa-093b2381037d" />
<img width="1920" height="1080" alt="photo_7_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/10f5dbf4-75b2-475e-ae87-c7f4a16534d4" />
<img width="1920" height="1080" alt="photo_8_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/62825014-bfab-4925-b096-0b91cf0dc675" />
<img width="1920" height="1080" alt="photo_9_2026-11-20_23-49-10" src="https://github.com/user-attachments/assets/ec2aaceb-6579-4fc5-a386-59ba31de55d1" />
</details>

**Download:** [latest release](https://github.com/dns-25/Simple-TV-Launcher/releases/latest) · **Discussion (Russian):** [4PDA](https://4pda.to/forum/index.php?showtopic=1129772)

## Features

**Free, lightweight and fast.** No channels, no recommendations, no extra services and no ads.

### Customization
- A configurable grid: banner or square-icon tiles, tile size from Auto to Huge, up to 15 square icons per row, grid position (top / center / bottom), fit-width or centered alignment, names and labels on the left / center / right, optionally no panel behind apps
- Move tiles around, sort them back alphabetically, hide apps from the home screen or independently from "All apps", move apps to the top of the list and give them custom names; batch hiding and moving to the top are supported
- Show or hide the date, optionally show the Vietnamese lunar date below it, the selected app name (with adjustable size), category labels, the weather widget and the top capsule buttons (search, input source, VPN, Bluetooth, network, "All apps", launcher and system settings)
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

## Wallpapers
A [wallpaper pack on Google Drive](https://drive.google.com/file/d/1ou_BwechTGbiR9tA5E9WUOuZsPeq6Zew/) for the home screen. Their color and texture shape the look of the whole launcher, so try them together with blur, dimming and saturation. Video backgrounds can be found, for example, [here](https://ihaqdonate.com/resources/backgrounds); converting them to mp4 keeps them small and makes sure the launcher picks them up. Just put wallpapers and video backgrounds into internal storage and the app will find them.

## Build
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

Tested on RockTek G2, Mecool KM2 Deluxe, Xiaomi TV A Pro 2026, Philips 50PUS8506/60. minSdk 21.

## License
MIT, see [LICENSE](LICENSE).
