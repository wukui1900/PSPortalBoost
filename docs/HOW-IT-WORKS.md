# How Portal Boost works

This is the technical background for people who want to understand, audit or improve the app. You don't need any of it to use Portal Boost.

## The idea

During Remote Play setup, the Portal sends the PS5 a "LaunchSpec": a JSON description of the stream it wants, including a bitrate of `25000` kbps. The PS5 honours whatever bitrate the LaunchSpec asks for, for the whole session. Change that one number before it reaches the PS5, and the PS5 streams at the higher rate.

[atameric/ps5-portal-high-bitrate](https://github.com/atameric/ps5-portal-high-bitrate) found where the number is and how to change it. That tool runs on a computer and uses ARP redirection to get in the path between Portal and PS5. ARP redirection needs raw sockets, which an unrooted Android phone doesn't have. Portal Boost gets into the path differently: it becomes the Portal's network.

## Network layout

```
                 home Wi-Fi (5 GHz, ch 36)             Wi-Fi Direct (same channel)
   PS5 ──cable── router  ─────────────────────  phone  ───────────────────────────  Portal
                                               relay gateway                  relay client
```

- The phone stays on home Wi-Fi and creates a Wi-Fi Direct group that the Portal sees as an ordinary WPA2 network. The relay tab lets you edit its name and password before starting.
- Wi-Fi Direct and the home connection share the phone's single radio. On the same channel they share airtime cleanly. On different channels the radio time-slices between them, and latency jumps to 100 ms or more. That's why the router must be on a fixed, non-DFS channel.
- If Wi-Fi Direct isn't available (Android 9 or older, or a failure), the app falls back to Android's LocalOnlyHotspot. It works, but the SSID and password change on every start and latency is worse.

## Session relay

All of this uses ordinary sockets. Nothing needs root.

| Port | Protocol | What Portal Boost does |
|---|---|---|
| 9302 | UDP | **Discovery.** The Portal broadcasts a search. The app answers with the PS5's own reply (cached from asking the PS5 directly), so the Portal treats the phone as the PS5. Wake-up requests are forwarded. |
| 9295 | TCP | **Session setup and control.** Relayed byte for byte. |
| 9296 | UDP | **Stream ("Takion").** Relayed both ways. The first large Portal→PS5 message is patched (below). |
| 9297 | UDP | **Bandwidth test ("senkusha").** Relayed. |

The relay marks packets with DSCP so Wi-Fi gives them priority: video to the Portal as AC_VI, input to the PS5 as AC_VO. UDP buffers are kept small (256 KB), so stale video is dropped on the phone and doesn't queue up behind newer frames.

## The patch

See [`Patch.kt`](../android/app/src/main/java/dev/portalboost/Patch.kt).

1. The Portal's first big Takion message (about 2.6 KB, split over two UDP packets) carries the LaunchSpec as a protobuf field: base64 text of a stream-cipher-encrypted JSON blob, normally 2296 characters.
2. The packet is matched narrowly: fixed header bytes, length, protobuf tag and version 20. Anything else passes through untouched.
3. The plaintext at offset 334 is `25000`. Because the cipher is a stream cipher, XOR-ing the ciphertext XORs the plaintext. The app decodes the few base64 characters around offset 334, XORs in a small delta, re-encodes them and writes them back. The packet length never changes.
   - One byte turns the leading `2` into `3`, `4`, `5` or `6` (35–65 Mbps).
   - Five bytes turn `25000` into `1e+05` or `2e+05` (100 or 200 Mbps).
4. The message authentication tag (GMAC) is still zero at this stage of the protocol, so the PS5 doesn't notice the change.

The app logs `PATCHED`, `NOT_MATCHED` or `WRONG_SIZE`, and the UI shows "Boost applied" or "Boost not applied" from that.

## Internet passthrough

The Portal checks internet access before starting Remote Play. The Wi-Fi Direct group has no general internet route, so use the HTTP/CONNECT address shown by the app (port `8080`) in the Portal's Wi-Fi proxy settings. The app forwards these connections through the phone VPN or a manual upstream HTTP proxy. By default it only serves the relay network; an optional setting also allows requests from the selected PS5 on the home LAN. See the [streaming and Clash routing guide](PS-PORTAL-STREAMING.zh-CN.md) for the separate PS5 proxy path.

## Where the extra latency comes from

The upstream desktop tool relays only the session start. After that, the PS5 streams straight to the Portal, so it adds no latency during play.

Portal Boost can't drop out like that. The Portal is on the phone's network and talks to the phone's address, so every video packet crosses two Wi-Fi hops (router → phone → Portal) on one radio. In testing this added 4–7 ms: about 4 ms on the Portal hop, plus some queueing on the home hop that grows with bitrate.

Ways to remove it, all outside the scope of an unrooted app:

- **Root:** ARP redirection, as upstream does.
- **A small always-on device** (a Raspberry Pi or a travel router) running the upstream tool.
- **USB-C Ethernet** on the phone for the home side. Not implemented yet; expected to bring it down to about 5–7 ms total.

## Diagnostics

The relay tab warns about DFS and channel mismatches. **Advanced** shows the last 10 log lines; **Open log file** shows the full current session log. It can include per-hop ping and video packet loss measured on the PS5 → phone leg; it cannot measure loss on the Portal leg. The file stays on the phone and is cleared when the next relay session starts.
