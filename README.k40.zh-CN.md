# Portal Relay K40

这是 [Portal Boost](https://github.com/Talgold3/portal-boost) 的红米 K40 测试版，基于上游提交 `6471f8287dfd01e8fba95c6dfa98d89462bf84e8`。保留上游 MIT 许可和署名。应用 ID 为 `dev.portalboost.k40`，可以和上游 APK 共存。

手机在家里的 Wi-Fi 上连接 PS5，同时创建 Portal 专用网络。中继响应 Portal 的主机发现并转发 Remote Play 连接，在匹配到新会话的启动包时修改码率请求。播放期间手机仍须运行中继；该方案不需要修改中兴路由器固件。

1. 打开 PS5，开启 Remote Play。PS5 优先用网线接主路由。K40 连主路由的 5 GHz Wi-Fi，关闭其他手机热点。首次测试让手机保持亮屏，App 留在前台。
2. 打开 **Portal Relay K40**，点 **Start**，允许附近设备权限。默认使用 45 Mbps 请求档。若自动找不到 PS5，在 **Advanced → PS5 → Address** 输入主机的局域网 IPv4 地址。
3. 等 App 显示等待 Portal 连接。首次在 Portal 上加入首页显示的 Wi-Fi 时，选择 **使用代理服务器**，填写首页显示的地址和端口。如果 Portal 已为同一网络保存相同的代理设置，直接重连即可。手机上的 VPN 或手动代理选项只决定互联网出口。
4. 在 Portal 上结束旧的 Remote Play 会话，再发起新连接。看 App 是否显示 **Applied**，然后检查画面、操作和实际 Mbps。若只想先测转发，**Advanced → More profiles** 可选 **Off**，它不改握手。
5. 如果 K40 的 Wi-Fi Direct 网络建不起来或 Portal 加不进去，先停止，在 **Advanced → Portal network** 打开本地热点选项，再启动。用本次显示的网络名、密码和代理地址重连。
6. 要恢复直连，在 App 点 **Stop**，让 Portal 连回家里的 Wi-Fi，再重新发起 Remote Play。

如果两个网络不能同时运行，App 会停止并在 **Advanced → Log** 显示原因。若能连通但画面卡顿，先比较 45 Mbps 与 Off；信道不一致时再考虑让主路由固定在非 DFS 的 5 GHz 信道（36、40、44、48）。码率档是握手请求值，画面是否更好要以真机表现为准。

### 诊断互联网连接

界面语言可在 **Advanced → Language** 切换为 **简体中文**。选择会立即应用并保留；若要切回英文，进入 **高级 → 界面语言**。诊断日志保留原始文本，便于排查。

- 如果 Portal 提示互联网不可用，确认已在该 Wi-Fi 的设置里选 **使用代理服务器**，地址是 App 当前显示的地址，端口为 `8080`。重新连接后，在 **Advanced → Log** 查看 `HTTP proxy:`。日志记录目标域名或 IP、端口、所选出口及 DNS 或 TCP 失败阶段。HTTPS 隧道保持加密；不记录 URL 路径、请求头或内容。没有日志不能证明 Sony 服务器不可达，可能是 Portal 没使用代理，或该流量不是 HTTP 代理支持的协议。
- **Advanced → Internet proxy** 默认选择 **Follow phone VPN**。打开 Clash Meta 等软件的 Android 系统 VPN，并确保分应用设置没有排除 **Portal Relay K40**。没有可用 VPN 时，App 不会自动直连互联网。
- 如需指定出口，选择 **Use a manual HTTP proxy**，分别填写上游 HTTP 代理的主机名或 IP 和端口。可以填手机本地监听地址（如 `127.0.0.1`）或家中 Wi-Fi 能访问的代理。支持无需认证的 HTTP 代理和支持 HTTP CONNECT 的 Clash 混合端口。保存后停止再启动中继。
- 两种模式只处理 Portal 发到 App 的 HTTP/HTTPS 请求；PS5 发现及串流仍走家中 Wi-Fi。Portal 上保存的代理地址和端口仍使用 App 首页显示的值。
- 若要查看 Portal 绕过 HTTP 代理的 DNS 或 UDP 等流量，需要在能观察该设备数据包的接入点或有抓包权限的设备上采集，当前 App 不是全流量抓包工具。

构建需要 JDK 17 和 Android SDK 34。在 `android` 目录执行：

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

输出在 `android/app/build/outputs/apk/debug/app-debug.apk`。
