# Portal Boost

本项目基于 [Portal Boost](https://github.com/Talgold3/portal-boost) 的提交 `6471f8287dfd01e8fba95c6dfa98d89462bf84e8`，保留上游 MIT 许可和署名。支持安装在 Android 8.0 及以上机型；应用 ID 沿用 `dev.portalboost.k40` 以保留旧版设置。中继能力取决于设备是否支持同时连接家庭 Wi-Fi 和创建中继网络。

手机在家里的 Wi-Fi 上连接 PS5，同时创建 Portal 专用网络。中继响应 Portal 的主机发现并转发 Remote Play 连接，在匹配到新会话的启动包时修改码率请求。播放期间手机仍须运行中继；该方案不需要修改中兴路由器固件。

[实测串流流程、请求清单与 Clash 分流配置](docs/PS-PORTAL-STREAMING.zh-CN.md)

1. 打开 PS5，开启 Remote Play。PS5 优先用网线接主路由。手机连主路由的 5 GHz Wi-Fi，关闭其他手机热点。首次测试让手机保持亮屏，App 留在前台。
2. 打开 **Portal Boost**，点 **Start**，允许附近设备权限。默认使用 45 Mbps 请求档。若自动找不到 PS5，在 **Advanced → PS5 → Address** 输入主机的局域网 IPv4 地址。
3. 等 App 显示等待 Portal 连接。首次在 Portal 上加入首页显示的 Wi-Fi 时，选择 **使用代理服务器**，填写首页显示的地址和端口。如果 Portal 已为同一网络保存相同的代理设置，直接重连即可。手机上的 VPN 或手动代理选项只决定互联网出口。
4. 在 Portal 上结束旧的 Remote Play 会话，再发起新连接。看 App 是否显示 **Applied**，然后检查画面、操作和实际 Mbps。若只想先测转发，在中继页画质码率中选 **关闭**，它不改握手。
5. 中继停止时，可直接在中继页编辑 Wi-Fi Direct 名称和密码，点 **保存中继网络**，或启动中继时一并保存。无法建立 Wi-Fi Direct 时 App 会尝试系统本地热点，以启动后显示的网络名、密码和代理地址为准。
6. 要恢复直连，在 App 点 **Stop**，让 Portal 连回家里的 Wi-Fi，再重新发起 Remote Play。

如果两个网络不能同时运行，App 会停止并在 **Advanced → Log** 显示原因。若能连通但画面卡顿，先比较 45 Mbps 与 Off；信道不一致时再考虑让主路由固定在非 DFS 的 5 GHz 信道（36、40、44、48）。码率档是握手请求值，画面是否更好要以真机表现为准。

### 诊断互联网连接

界面语言可在 **Advanced → Language** 切换为 **简体中文**。选择会立即应用并保留；若要切回英文，进入 **高级 → 界面语言**。高级页显示最近 10 行，点 **打开日志文件** 可查看当前会话的完整日志。下次启动中继时会替换旧日志。

- 如果 Portal 提示互联网不可用，确认已在该 Wi-Fi 的设置里选 **使用代理服务器**，地址是 App 当前显示的地址，端口为 `8080`。重新连接后，在 **Advanced → Log** 查看 `HTTP proxy:`。日志记录目标域名或 IP、端口、所选出口及 DNS 或 TCP 失败阶段。HTTPS 隧道保持加密；不记录 URL 路径、请求头或内容。没有日志不能证明 Sony 服务器不可达，可能是 Portal 没使用代理，或该流量不是 HTTP 代理支持的协议。
- **Advanced → Internet proxy** 默认选择 **Follow phone VPN**。打开 Clash Meta 等软件的 Android 系统 VPN，并确保分应用设置没有排除 **Portal Boost**。没有可用 VPN 时，App 不会自动直连互联网。
- 如需指定出口，选择 **Use a manual HTTP proxy**，分别填写上游 HTTP 代理的主机名或 IP 和端口。可以填手机本地监听地址（如 `127.0.0.1`）或家中 Wi-Fi 能访问的代理。支持无需认证的 HTTP 代理和支持 HTTP CONNECT 的 Clash 混合端口。保存后停止再启动中继。
- 两种模式只处理 Portal 发到 App 的 HTTP/HTTPS 请求；PS5 发现及串流仍走家中 Wi-Fi。Portal 上保存的代理地址和端口仍使用 App 首页显示的值。
- 若要查看 Portal 绕过 HTTP 代理的 DNS 或 UDP 等流量，需要在能观察该设备数据包的接入点或有抓包权限的设备上采集，当前 App 不是全流量抓包工具。

### PS5 的独立代理与备用方案

推荐日常使用手机 Clash 的局域网代理端口（如 `7890`），按 PS5 的来源地址和域名分流。这样关闭 Portal Boost 后，PS5 仍可使用在线的 Clash；下载流量可以直连。见[请求清单和规则示例](docs/PS-PORTAL-STREAMING.zh-CN.md)。

也可以临时使用 Portal Boost 的代理：PS5 保持连接家庭网络，打开 **高级 → 互联网代理 → 让 PS5 使用手机 VPN**，重启中继，然后在 PS5 当前网络的高级设定中填写 App 显示的家庭网代理地址和端口。这条路径需要 Portal Boost 保持运行，并且只接受当前选定 PS5 的局域网 IP。日志中的 `PS5 HTTP proxy:` 可区分主机的请求。

PS5 的 HTTP/HTTPS 请求使用手机系统 VPN，独立于 Portal 的互联网出口选择。此设置不会转发 PS5 的 UDP，也不能代替主机加速器的全部功能。要恢复 PS5 原有联网方式，在主机的网络高级设定中将代理服务器改为不使用。

构建需要 JDK 17 和 Android SDK 34。在 `android` 目录执行：

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

输出在 `android/app/build/outputs/apk/debug/app-debug.apk`。
