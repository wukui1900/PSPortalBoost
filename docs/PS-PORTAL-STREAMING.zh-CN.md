# PS Portal → PS5：从联网、待机唤醒到局域网串流

本文基于家庭网络实测，记录 PS Portal 通过 Android 上的 Portal Boost 连接自家 PS5 的流程，不涉及 Portal 云串流或跨互联网连接异地 PS5。地址、代理配置名、节点名均为示例，时间线只保留相对耗时。

## 1. 日常使用的配置

| 设备 | 网络与配置 |
| --- | --- |
| PS5 | 留在家庭网络。示例地址为 `192.0.2.20`。在当前使用的有线或无线连接里，HTTP 代理设为 **`192.0.2.10:7890`**（手机 Clash）。启用远程游玩；需要待机唤醒时打开「保持与互联网连接」和「允许通过网络启动 PS5」。Portal 和 PS5 使用同一 PSN 账号。 |
| Android 手机 | 家庭网示例地址为 `192.0.2.10`。Clash Meta for Android 启用 **`RemotePlay-LAN`**，使用规则模式、打开局域网共享和 Android 系统 VPN。Portal Boost 的「互联网代理」选跟随手机 VPN，确认 Clash 的分应用设置未排除 Portal Boost。平时 PS5 只需要手机和 Clash 在线；串流时再启动 Portal Boost。 |
| PS Portal | 加入 Portal Boost 显示的中继 Wi‑Fi，将该 Wi‑Fi 的代理设为 **`198.51.100.1:8080`**。网络名称或代理地址变动时，以 App 实际显示为准。 |
| 家庭路由器 | 保持家庭网互通，给 PS5 和手机当前使用的网卡分别做 DHCP 保留，避免地址变化后代理和白名单失效。若需要对比日志，先保持 PS5 的接入方式不变。无需为本方案向公网开放端口。 |

两个端口服务不同：`7890` 是 Clash 给 PS5 的外网 HTTP/HTTPS 入口；`8080` 是 Portal Boost 给中继 Wi‑Fi 上的 Portal 的外网 HTTP/HTTPS 入口。**游戏音视频和手柄输入走手机 App 的局域网 UDP 中继，不走这两个代理端口，也不会经 Clash 节点转发。** PS5 上填写了代理，不等于它的所有 DNS、UDP 或其他未使用系统 HTTP 代理的流量都会被 Clash 接管。手机掉线或 Clash 停止时，仍依赖 `7890` 的 PS5 请求也会失败；`DIRECT` 不能让一个已停止的代理入口继续服务。

## 2. 每一步是谁发起的

```mermaid
sequenceDiagram
    participant P as PS Portal
    participant A as Portal Boost（手机）
    participant S as PS5（家庭网）
    participant C as Clash（手机）
    participant I as Google / PSN / Gaikai
    A->>S: UDP 9302 SRCH：先查已保存地址，再尝试广播
    S-->>A: 发现回复：主机名、状态（待机或在线）
    P->>A: HTTP / HTTPS CONNECT 到 8080
    A->>C: 手机 VPN 接管 App 新建的外网连接
    C->>I: 按 Portal 对应域名规则出站
    P->>A: UDP 9302 SRCH 和 WAKEUP
    A-->>P: 从手机地址返回缓存的 PS5 发现回复
    A->>S: 将 WAKEUP 转发给实际 PS5
    S->>C: 自己的 PSN 请求经 LAN 7890 发出
    C->>I: 按 PS5 来源地址和目标域名出站
    S-->>A: 随后的发现查询显示 200 Ok
    P->>A: TCP 9295：会话建立和控制
    A->>S: 双向原样转发 TCP
    Note over S,I: 成功样本此时也观察到 PS5 访问三个 Gaikai 域名
    P->>A: UDP 9297 测速，UDP 9296 串流协商
    A->>S: 双向转发 UDP；匹配时改写 9296 启动包的码率
    S-->>A: UDP 9296：音视频等串流数据
    A-->>P: 将音视频发给 Portal；反向转发输入和反馈
```

| 阶段 | 发送方 → 目的地 | 请求和响应 |
| --- | --- | --- |
| 查找主机 | 手机 → PS5，UDP `9302` | App 发 `SRCH * HTTP/1.1`，这是 UDP 发现消息里的文本格式。PS5 返回状态和主机信息；`620 Server Standby` 表示待机，`200 Ok` 表示发现回复显示在线，不能单独证明串流已经建立。 |
| Portal 联网 | Portal → 手机 `:8080` → Clash → 外网 | 明文 HTTP 请求或 HTTPS `CONNECT`。手机 App 另建上游连接，Clash 经手机 VPN 看到的是这个新连接，所以不能按 Portal 的中继网 IP 给这些请求分流。 |
| Portal 查找和唤醒 | Portal → 手机 → PS5，UDP `9302` | Portal 发送 `SRCH`；App 在中继网回答真实 PS5 的缓存回复。在 PS5 待机时，Portal 发 `WAKEUP`，App 原样转发。随后通过再发发现请求观察 PS5 是否从待机转为在线。 |
| PS5 外网请求 | PS5 → 手机 Clash `:7890` → 外网 | PS5 自己发起 PSN、Gaikai 等连接。使用 `7890` 时 Clash 保留来源 `192.0.2.20`，可单独为它设白名单和直连兜底。没有证据表明 Gaikai 请求就是唤醒指令；实测它们出现在唤醒之后、局域网会话建立期间。 |
| TCP 握手 | Portal 发起 → 手机 → PS5，TCP `9295` | App 分别建立两段 TCP 连接，双向转发会话建立与控制的字节。按开源客户端实现，这一阶段涉及会话请求、挑战与控制通道；实测只记录连接及关闭，未解码官方 Portal 所用的具体认证字段。 |
| UDP 测试与协商 | Portal 发起 → 手机 → PS5，UDP `9297`、`9296` | `9297` 为带宽测试路径；`9296` 承载 Takion 会话与正式串流。App 只在认识的 Portal→PS5 启动包中改写 LaunchSpec 的码率字段，不改变包长；选择「关闭（原始画质）」时不改包。 |
| 正式串流 | PS5 → 手机 → Portal；反向回传输入与反馈，UDP `9296` | 画面和声音走 PS5 到 Portal 方向，操控、反馈等走反方向。由于 Portal 接在手机的独立网络，App 必须持续转发。目标 45 Mbps 是协商值，实际吞吐随画面和会话变化；应用不会解密、播放或转码音视频。 |

对应代码：[PS5 发现](../android/app/src/main/java/dev/portalboost/Ps5Finder.kt)、[局域网中继](../android/app/src/main/java/dev/portalboost/Proxy.kt)、[码率改写](../android/app/src/main/java/dev/portalboost/Patch.kt)、[互联网代理](../android/app/src/main/java/dev/portalboost/HttpProxy.kt)。协议层次也可参见 Chiaki NG 的 [会话实现](https://github.com/chiaki-ng/chiaki-ng/blob/main/lib/src/session.c) 和 [Takion 实现](https://github.com/chiaki-ng/chiaki-ng/blob/main/lib/src/takion.c)。PS5 设置以 [PlayStation 官方指南](https://www.playstation.com/en-us/support/hardware/playstation-remote-play-on-psportal/) 为准。

## 3. 实测的外部域名

以下是日志看见的目标及其分流依据。域名对应的业务用途是定位线索；HTTPS 只记录 CONNECT 目标和建连情况，不能从日志知道加密后的响应码、正文或某个域名是否每一次都不可缺少。

| 来源 | 目标（实测带端口） | 观察到的阶段 / 示例规则 |
| --- | --- | --- |
| Portal | `www.google.com:443`、`connectivitycheck.gstatic.com:80` | 加入中继网后的联网检查窗口；两条精确规则走 `PS-Portal`。 |
| Portal | `remoteprovisioning.googleapis.com:443` | 联网后同时出现；示例没有为它插入专用规则，按原订阅规则处理。日志仅证明手机新建的该连接经 Android VPN 并连通 TCP。 |
| Portal | `feature.api.playstation.com:443`、`telemetry-web.api.playstation.com:443`、`ca.account.sony.com:443`、`dwc.dl.playstation.net:443` | 联网、功能探测、遥测及账号相关候选；按 PlayStation/Sony 后缀走 `PS-Portal`。日志出现遥测不能证明遥测是串流前提。 |
| Portal | `m.np.playstation.com:443`、`mobile-pushcl.np.communication.playstation.net:443`、`remoteplay.dl.playstation.net:443` | 开始连接 PS5 前后，按相同后缀规则走 `PS-Portal`。最后一个目标也可由 PS5 发起，需要按来源区分。 |
| PS5 | `ps5.np.playstation.net:443`；历史还见 `ena.net.playstation.net:80`、`ps5cel.np.dl.playstation.net:443` | PSN 会话及联网阶段的候选；PS5 精确白名单走 `PS-Portal`。示例白名单还保留 `urlconfig.api.playstation.com`、`remoteplay.dl.playstation.net` 和 `account.sony.com` 后缀，不能把规则清单视作每轮都有的实测请求。 |
| PS5 | `cc.prod.gaikai.com:443`、`config.cc.prod.gaikai.com:443`、`rp.cc.prod.gaikai.com:443` | 成功样本在 TCP 建立至 UDP 启动的窗口先后出现，三条都命中 `GAIKAI-VERIFIED`。更早失败样本中，前两条在 `GAIKAI-PREVIOUS`，没有观察到进入 UDP。 |
| PS5 | `gst.prod.dl.playstation.net:80`、`sgst.prod.dl.playstation.net:443` | 下载测试走 PS5 来源 `DIRECT` 兜底，用户确认下载进度持续增加。历史也观察到 `image.api.playstation.com:443` 等日常请求从相同兜底直连。 |

## 4. 成功和超时样本

**主样本：PS5 使用 `7890`，第三方主机加速器全程关闭。** 同时验证了两个代理入口、待机唤醒和下载直连。

| 相对时间 | 日志事件 |
| --- | --- |
| 唤醒前 | PS5 返回 `620 Server Standby`，Portal 随后发出第一条 `WAKEUP`，手机将其转给 PS5。 |
| 首次唤醒后约 17.5 秒 | PS5 访问 `ps5.np.playstation.net`；发现回复变为 `200 Ok`。 |
| 进入 TCP 握手 | Portal 发起 TCP `9295`；PS5 陆续访问三个 Gaikai 域名。 |
| 首条 TCP 会话后约 5.4 秒 | 先见 UDP `9297`，随后 UDP `9296` 建流并记录启动包改写。样本峰值约 38.6 Mbps；下载域名 `sgst.prod.dl.playstation.net` 仍走直连。 |

**另一轮对照**保存了 Portal 侧的完整顺序：发现待机主机 → Google/PlayStation 联网请求 → 首次 `WAKEUP` → 主机在线 → 访问 `remoteplay.dl.playstation.net` → TCP `9295` → UDP `9297/9296` 和启动包改写。这轮没有保留 PS5 的 Clash 命中明细，无法据此确认主机外部连接的出口。


**历史对照。** 较早用 `7890` + `GAIKAI-PREVIOUS` 的尝试反复在 TCP 握手约 10.3 秒后关闭，没有进入 UDP；临时把 PS5 改到 Portal Boost 的 `8080` 后曾恢复，此时 Gaikai 请求随 Clash 的默认组出到 `GAIKAI-VERIFIED`，但部分游戏下载也走了节点。再把 PS5 切回 `7890`，只改这三条 Gaikai 规则的目标节点，验证恢复且下载仍直连。这个对照支持优先检查这三条域名及节点；还不足以确定此前的故障发生在 DNS、TLS、服务端策略或节点链路的哪一层，也不能归因为「Sony 全站故障」或「Chiaki 注册占用通道」。更早用 UU 能恢复的经历，同样不能证明 UU 与 Clash 走的是完全相同的路径。

## 5. Clash 分流规则：关键是顺序

下面是 **由实测分流规则整理出的示例**，用于合并到已有订阅/覆盖配置，不能单独导入：没有节点地址、订阅、密码、DNS 或原规则。文中的 `192.0.2.0/24` 和 `198.51.100.0/24` 是文档专用网段，不能直接使用。将 `192.0.2.20` 换成 PS5 当前的局域网地址；将 `PS-Portal` 和 `GAIKAI-VERIFIED` 换成自己配置中经完整串流验证的策略组或节点。已有其他 LAN 设备也使用此代理时，应基于需要保留它们的允许地址，避免直接覆盖。

```yaml
mode: rule
mixed-port: 7890
allow-lan: true
bind-address: "*"
lan-allowed-ips:
  - 127.0.0.1/32
  - 192.0.2.20/32

rules:
  # PS5 允许走节点的 PSN、配置和账号域名
  - 'AND,((SRC-IP-CIDR,192.0.2.20/32),(DOMAIN,ps5.np.playstation.net)),PS-Portal'
  - 'AND,((SRC-IP-CIDR,192.0.2.20/32),(DOMAIN,ena.net.playstation.net)),PS-Portal'
  - 'AND,((SRC-IP-CIDR,192.0.2.20/32),(DOMAIN,urlconfig.api.playstation.com)),PS-Portal'
  - 'AND,((SRC-IP-CIDR,192.0.2.20/32),(DOMAIN,ps5cel.np.dl.playstation.net)),PS-Portal'
  - 'AND,((SRC-IP-CIDR,192.0.2.20/32),(DOMAIN,remoteplay.dl.playstation.net)),PS-Portal'
  - 'AND,((SRC-IP-CIDR,192.0.2.20/32),(DOMAIN-SUFFIX,account.sony.com)),PS-Portal'
  # PS5 实测有效的 Gaikai 出口
  - 'AND,((SRC-IP-CIDR,192.0.2.20/32),(DOMAIN,cc.prod.gaikai.com)),GAIKAI-VERIFIED'
  - 'AND,((SRC-IP-CIDR,192.0.2.20/32),(DOMAIN,config.cc.prod.gaikai.com)),GAIKAI-VERIFIED'
  - 'AND,((SRC-IP-CIDR,192.0.2.20/32),(DOMAIN,rp.cc.prod.gaikai.com)),GAIKAI-VERIFIED'
  # PS5 的其余代理请求走直连，包括游戏下载
  - 'SRC-IP-CIDR,192.0.2.20/32,DIRECT'
  # Portal 经手机 VPN 发起的连接；也可能匹配手机其他 App 的同域请求
  - 'DOMAIN,www.google.com,PS-Portal'
  - 'DOMAIN,connectivitycheck.gstatic.com,PS-Portal'
  - 'DOMAIN-SUFFIX,account.sony.com,PS-Portal'
  - 'DOMAIN-SUFFIX,playstation.com,PS-Portal'
  - 'DOMAIN-SUFFIX,playstation.net,PS-Portal'
  # 保留原订阅其余规则及最后的 MATCH；这不是一个完整 rules 列表。
```

- Mihomo 从上到下匹配。**PS5 精确例外 → PS5 来源兜底 `DIRECT` → Portal 域名后缀 → 原有一般规则及 `MATCH`**。若原配置开头有明确的拦截规则，检查它们也没有提前吞掉上述必要域名。PS5 的 IP 变动就同时更改 LAN 白名单与来源规则，或恢复 DHCP 保留。若希望再缩小 Portal 的代理范围，可逐个尝试从后缀改为实测域名，但不建议直接删除广域规则作为日常配置；每次只改一项并回测冷启动、待机唤醒和账号联网。
- `DIRECT` 意味着「Clash 收到请求后，经手机家庭网的普通出口连接服务」，仍有本地代理这一步，不计代理节点流量。此配置用「已验证的例外 + 其他默认直连」实现少走节点；静态规则不会逐个 URL 试探直连再自动回退。不能只看对某个节点的延迟测试，要用待机开始的完整串流验证。
- PS5 日常使用 `7890`。临时改到 App 的家庭网 `8080` 会受到 App 是否运行、是否允许 PS5 使用该入口等限制，而且 Clash 看到的是手机转建的连接，导致按 PS5 来源写的 `DIRECT` 可能失效；历史下载就是这样被带到代理节点的。

参考：[Mihomo 局域网共享、监听与白名单](https://wiki.metacubex.one/en/config/general/)、[Mihomo 路由规则与 AND 条件](https://wiki.metacubex.one/en/config/rules/)。

## 6. 出问题时先看哪一段

| 现象 | 先找到这个证据，再决定改什么 |
| --- | --- |
| Portal 显示「连接互联网以继续」 | Portal Boost 日志应出现 Portal 的 Google/PlayStation HTTP 或 CONNECT。没有请求先检查 Portal 是否加入正确 Wi‑Fi、是否保存了 `198.51.100.1:8080`；有请求但上游失败，再检查 Clash VPN、分应用排除和命中节点。TCP 已连通也不能推出 HTTPS 业务成功。 |
| Portal 找不到或唤不醒 PS5 | 从待机测，查看 `SRCH`、`WAKEUP ... forwarded`、`620` 是否变成 `200 Ok`。只有转发没有状态变化，先确认待机两项设置、PS5 实际 IP 和家庭网互通；可手动开机区分唤醒问题与后续握手问题。 |
| 已在线，但「连接 PS5 花费时间过长」 | 查看是否有 TCP `9295`、是否转入 UDP `9297/9296`。若停在 TCP，按同一时间窗查手机 Clash：来源应是 PS5，三条 Gaikai 是否命中预期节点，有无拨号失败。若三条命中且仍超时，再考虑路由隔离、控制会话或节点服务路径，避免一开始就切全局代理。 |
| 有画面但未提码率 | 区分有 `UDP 9296` 与有 `PATCHED`。切到非关闭档并结束旧会话，重新开始连接；恢复旧会话可能没有新的启动包。即使出现 `PATCHED`，也以实测吞吐和画面为准。 |
| 游戏下载消耗了节点流量 | 在 Clash 日志找 PS5 来源访问 `gst.prod.dl.playstation.net` 或 `sgst.prod.dl.playstation.net`，应是 `DIRECT`。若来源变成手机 VPN 地址，确认 PS5 是否误用 `8080`；若仍是 PS5 但走节点，查规则顺序和实际 IP。 |

复测时打开 App 的「高级 → 打开日志文件」并同步看 Clash 日志。先保存当前会话证据再启动下一轮，因为下一次启动中继会清空上一次文件。Portal Boost 的日志只覆盖其 HTTP 代理和已实现的局域网中继；要得到各设备完整的 DNS、UDP、直连外网或精确 TLS 错误，需要在对应网络链路抓包或增加专门诊断。
