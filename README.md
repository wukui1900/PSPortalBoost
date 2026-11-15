# Portal Boost

**Sharper PS5 Remote Play on the PlayStation Portal, from an unrooted Android phone.**

Portal Boost creates a private Wi-Fi network for the PS Portal and relays Remote Play to your PS5. When it recognizes a new session's startup packet, it can change the requested bitrate. Actual throughput depends on the console, the game and the network.

No root, no jailbreak, no changes to the Portal or PS5 firmware. It's a normal Android app.

<p align="center">
  <img src="docs/screenshots/start.jpg" width="240" alt="Main screen with the Start button and quality choice">
  <img src="docs/screenshots/running.jpg" width="240" alt="Running, with router channel and PS5 checks passed">
</p>

> Independent community project. Not affiliated with or endorsed by Sony. Use at your own risk.

[中文使用说明](README.k40.zh-CN.md) · [串流时序、排查与 Clash 配置](docs/PS-PORTAL-STREAMING.zh-CN.md)

## Results

Tested with a Galaxy S25, a PlayStation Portal and a wired PS5, router on 5 GHz channel 36 at 40 MHz:

| | Stock | Portal Boost (profile 65) |
|---|---|---|
| Stream bitrate | ≈ 20 Mbps | ≈ 47–60 Mbps |
| Latency shown on the Portal | ≈ 4 ms | ≈ 8–11 ms |
| Stutter | none | none |

**The trade-off:** the video passes through the phone, so it makes two Wi-Fi hops instead of one. That adds about 4–7 ms. Most people won't feel it, but if you play competitive shooters, try it before you commit.

These figures are from the upstream test setup. Results vary by phone and router. See [Reporting a problem](#reporting-a-problem).

## Requirements

- **Android 8 or newer.** Custom Wi-Fi Direct credentials require Android 10 or newer and compatible Wi-Fi hardware. If Wi-Fi Direct cannot start, the app tries Android's local hotspot. The phone must be able to stay connected to home Wi-Fi while creating the relay network.
- **PS5 on the same home network**, preferably wired. Enable Remote Play, and enable network wake in rest mode if you intend to wake the console remotely.
- A stable 5 GHz connection on a non-DFS channel is recommended. See [Why the router channel matters](#why-the-router-channel-matters).

## Install

Build the APK using the steps under [Building](#building), then install it on your phone.

## Setup

1. Connect the phone to the same home network as the PS5. In **Advanced → Internet proxy**, choose **Follow phone VPN** or enter a manual upstream HTTP proxy. In VPN mode, make sure the VPN includes Portal Boost.
2. On the relay tab, edit the Wi-Fi name or password directly if needed. Tap **Save relay Wi-Fi**, or tap **Start** to validate and save the edits before starting. The network name and password shown after startup are the ones in use.
3. On the Portal, join the Wi-Fi shown in the app. Set **Proxy server** to **Use** and enter the displayed proxy address and port (normally `8080`). The Portal remembers these values for the same Wi-Fi network.
4. Start a new Remote Play session. Portal Boost displays the discovered console's name and reports whether it changed the startup packet.

For stock quality through the relay, select **Off**. To skip the relay entirely, stop the app and reconnect the Portal to home Wi-Fi. If your PS5 also needs a proxy, the [Clash guide](docs/PS-PORTAL-STREAMING.zh-CN.md) shows how to use a separate LAN listener, keep game downloads direct, and avoid depending on Portal Boost for the console's internet access.

## Quality profiles

| Profile | Requested bitrate | When to use |
|---|---|---|
| **45** (default) | 45 Mbps | Start here on a busy Wi-Fi network |
| 55 | 55 Mbps | Sharper, with headroom |
| 65 | 65 Mbps | Higher quality when the connection can sustain it |
| 100 | 100 Mbps | Highest quality; needs a clean 5 GHz channel |
| Off | Original request | Relay without changing bitrate |

The PS5 keeps the bitrate it was given until the session ends. To switch profiles, stop Portal Boost, close Remote Play on the Portal, then start both again.

## Why the router channel matters

The phone has one Wi-Fi radio. It talks to your router and to the Portal at the same time, and that only works well when both links use the **same channel**:

- **Auto** often picks a DFS channel (for example 64). Wi-Fi Direct can't use DFS channels, so the Portal network lands on a different channel. The radio then hops between the two, and latency becomes unplayable.
- **160 MHz or 80 MHz** gave latency spikes in testing. **40 MHz** was the sweet spot. 20 MHz was stable too, but not better.

The app checks this and warns you when the channel is wrong.

## How it works

1. The phone joins your home Wi-Fi and creates a Wi-Fi Direct group that the Portal joins as a normal Wi-Fi network.
2. The Portal looks for the PS5 with a UDP broadcast. Portal Boost answers it, so the Portal connects to the phone.
3. The phone relays the session to the PS5 (TCP 9295, UDP 9296 and 9297).
4. If a supported startup packet is found and a bitrate profile is selected, the app changes the bitrate request. Audio, video and input still pass through the phone on the local network.
5. The HTTP proxy on port 8080 handles the Portal's web requests separately. By default it accepts clients from the relay network; an optional setting also allows the selected PS5 from the home network.

More detail in [docs/HOW-IT-WORKS.md](docs/HOW-IT-WORKS.md).

## Privacy

- No app accounts, analytics or ads. The app sends local PS5 discovery probes and makes upstream connections for proxied requests.
- The app does not store or decrypt the audio or video payload or decrypt HTTPS traffic.
- The **Advanced** tab shows the last 10 log lines. **Open log file** shows the full session log, stored locally and cleared at the next relay start. When sharing a log, remove local addresses, host names and other identifying details.

## Reporting a problem

Open an [issue](../../issues) and include:

- Phone model and Android version
- Router model, 5 GHz channel and width
- The profile you used, and what the Portal showed for latency
- A redacted excerpt from **Advanced → Open log file**, covering the failure

Tested it and it works? Please file a **Works on my setup** issue too, so others know which phones and routers are good.

## Desktop version

[`portal_proxy.py`](portal_proxy.py) is the original proof of concept for Windows, macOS or Linux. It needs Python 3 and a machine the Portal can reach:

```sh
python3 portal_proxy.py --ps5 <PS5_IP> --profile 65
```

The Android app is the maintained version.

## Building

Requires JDK 17 and the Android SDK (platform 34).

```sh
cd android
./gradlew testDebugUnitTest assembleDebug
```

The APK is in `android/app/build/outputs/apk/debug/`.

## Credits

- The bitrate patch comes from [atameric/ps5-portal-high-bitrate](https://github.com/atameric/ps5-portal-high-bitrate) (MIT), which does the same thing from a computer using ARP redirection. Go give it a star.
- Protocol background from [chiaki-ng](https://github.com/streetpea/chiaki-ng).

## License

MIT. See [LICENSE](LICENSE) and [NOTICE](NOTICE).

PlayStation, PS5 and PlayStation Portal are trademarks of Sony Interactive Entertainment Inc.
