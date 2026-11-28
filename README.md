# GuildBan

**去中心化的跨服封禁名单共享插件** · Paper 26.2+ / Java 25

A 服封了谁，B 服自动拦，并且在踢出界面告诉玩家：**是被哪台服务器、因为什么封的**。

不需要中心服务器、不需要数据库、不需要密码——两台服之间只要交换一串订阅密钥。

[English](README.en.md) · [OP 手册](OP手册.md)

---

## 界面预览

| 命令帮助 | 生成订阅密钥 |
| --- | --- |
| ![命令帮助](docs/images/help.png) | ![生成订阅密钥](docs/images/share.png) |

| 封禁列表 | 玩家被拦截时看到的界面 |
| --- | --- |
| ![封禁列表](docs/images/banlist.png) | ![踢出界面](docs/images/kick.png) |

| 查询某个玩家 |
| --- |
| ![查询玩家](docs/images/check.png) |

> 以上为界面示意（按插件真实输出绘制），实际显示以游戏内为准。

---

## 目录

- [界面预览](#界面预览)
- [它能做什么](#它能做什么)
- [为什么没有中心服务器](#为什么没有中心服务器)
- [安装](#安装)
- [快速开始：两台服互通](#快速开始两台服互通)
- [命令](#命令)
- [权限](#权限)
- [配置说明](#配置说明)
- [玩家看到什么](#玩家看到什么)
- [工作原理](#工作原理)
- [安全提示](#安全提示)
- [兼容性](#兼容性)
- [已知限制](#已知限制)
- [更新记录](#更新记录)
- [致谢与许可](#致谢与许可)

---

## 它能做什么

| 能力 | 说明 |
| --- | --- |
| 名单同步 | 订阅其他服务器的封禁名单，按周期自动拉取 |
| 登录拦截 | 玩家命中阈值时拒绝进入，并写明理由与来源服务器 |
| 查询 | `/gban check <玩家>` 查某人被哪些服封了、为什么封 |
| 全量列表 | `/gban banlist <页码>` 分页查看所有封禁记录 |
| 白名单 | 本服永不拦截指定玩家 |
| 来源兼容 | 原版封禁表、LiteBans、AdvancedBan |

## 为什么没有中心服务器

GuildBan 借用 Minecraft 的 **Server List Ping**：把封禁名单塞进服务器列表响应里。

- 发布方：在 `GUILDBAN` 这个虚拟主机名的 ping 里，把名单当 MOTD 返回
- 订阅方：自己按周期去 ping 对方，拿到名单后缓存

所以不需要开放额外端口、不需要 API 服务、不需要数据库，只要对方的**游戏端口**能连通即可。

代价是名单**明文传输**（见[安全提示](#安全提示)）。

## 安装

1. 服务端：**Paper 26.2 或更高**，Java **25**
2. 把 `GuildBan-1.2.jar` 放进 `plugins/`
3. 启动服务器，生成 `plugins/GuildBan/config.yml`
4. 给自己 OP，或分配 `guildban.admin` 权限

## 快速开始：两台服互通

**第一步：在提供名单的服生成密钥**

```
/gban share a.example.com
```

- 端口默认按 **25565**；对外端口不是 25565 就写出来：

  ```
  /gban share a.example.com:1010
  ```

- 聊天里会出现一段密钥（可点击复制）：

  ```
  bWMuZXhhbXBsZS5jb206MjU1NjU=
  ```

密钥就是 `域名:端口` 的 Base64，不含任何机密。

**第二步：在要拉名单的服订阅**

```
/gban subscribe bWMuZXhhbXBsZS5jb206MjU1NjU=
→ 已添加订阅：a.example.com:25565
```

**第三步：确认**

```
/gban status
```

看到「订阅服务器数 1」「已同步他服封禁 N 人」就通了。

> 双向互通 = 两边各做一次（各自 `share` 出密钥，互相 `subscribe`）。
> 只想 B 拦 A 封的人，做单向就够了。

**注意**：默认配置的 `AccessControl` 只允许 `localhost` 拉取。跨服使用前，把对方 IP 加进白名单，或关闭访问控制：

```yaml
Settings:
  Broadcast:
    AccessControl:
      Enabled: false      # 或者把对方 IP 加进 Whitelist.IPList
```

## 命令

主命令 `/gban`，别名 `/gb`。所有命令需要 `guildban.admin` 权限。

| 命令 | 说明 |
| --- | --- |
| `/gban check <玩家名>` | 查某人被哪些服封禁、理由是什么 |
| `/gban status` | 本服/已同步人数、订阅与开关状态 |
| `/gban share <域名[:端口]>` | 生成本服的订阅密钥 |
| `/gban subscribe <密钥>` | 订阅其他服务器 |
| `/gban exempt <地址[:端口]>` | 取消某条订阅 |
| `/gban interval` | 查看拉取间隔，并立刻拉取一次 |
| `/gban interval 20m` | 修改拉取间隔（1m ~ 24h） |
| `/gban whitelist add\|remove <玩家>` | 白名单：永不拦截此人 |
| `/gban banlist <页码>` | 分页查看全部封禁记录（每页 5 条） |
| `/gban reload` | 重载 `config.yml` |

`/gban` 或 `/gban help` 会列出以上命令。

## 权限

| 权限 | 默认 | 作用 |
| --- | --- | --- |
| `guildban.admin` | OP | 使用 `/gban` 全部命令 |
| `guildban.getnotified` | OP | 收到"玩家被别服封禁""订阅失败"等提醒 |
| `guildban.ignore` | 无 | 无视他服封禁（白名单式放行） |

## 配置说明

完整注释见 `plugins/GuildBan/config.yml`，这里只列常改的：

| 配置项 | 默认 | 作用 |
| --- | --- | --- |
| `Settings.WarnThreshold` | `1` | 命中几台服务器时提醒管理员（0 = 关闭） |
| `Settings.BanThreshold` | `1` | 命中几台服务器时拒绝登录（0 = 只提醒） |
| `Settings.IgnoreOP` | `true` | OP 不受拦截，仅记录日志 |
| `Settings.BroadcastWarning` | `false` | 提醒是否广播给全服玩家 |
| `Settings.Broadcast.Enabled` | `true` | 是否对外提供名单 |
| `Settings.Broadcast.ExcludeIfReasonContain` | `['local']` | 理由含这些关键词时不共享（如本地测试封禁） |
| `Settings.Broadcast.AccessControl` | 开，白名单 `localhost` | 谁能拉取本服名单、最小请求间隔 |
| `Settings.Tasks.LocalBanListRefreshPeriod` | `1.0` | 多久重扫本服封禁（分钟） |
| `Settings.Tasks.SubscriptionRefreshPeriod` | `10.0` | 多久拉一次订阅（分钟，1m~24h） |
| `UUIDWhitelist` | `[]` | 永不拦截的玩家 UUID |

> 改完执行 `/gban reload`，不用重启。

## 玩家看到什么

被别服封禁的玩家进服时会被拒绝，踢出界面显示：

```
你因「作弊（飞行）」被 127.0.0.1:25565 封禁，无法进入本服。
如有疑问，请联系以上服务器管理员
```

被多台服务器封禁时：

```
你因「作弊（飞行）」被 127.0.0.1:25565 等 3 个服务器封禁，无法进入本服。
如有疑问，请联系以上服务器管理员
```

- 优先显示**有理由**的那条来源
- 理由里的颜色代码会被清除，超长截断
- 文案可在 `config.yml` 的 `Message.KickMessage` / `Message.KickFooter` 里改

`/gban banlist` 的输出：

```
GuildBan » 封禁记录 · 第 1/2 页 · 共 7 条
1. Steve · 127.0.0.1:25565 · 作弊（飞行）
2. Alex · 本服 · 破坏建筑
翻页：/gban banlist 2（共 2 页）
```

## 工作原理

| 项目 | 值 |
| --- | --- |
| 触发方式 | Server List Ping，handshake 主机名 `GUILDBAN` |
| 返回内容 | 名单 JSON 作为 MOTD |
| 字段 | `uuid` / `name`（玩家名，可缺省）/ `reason` |
| 加密 | **无**（明文） |
| 缓存文件 | `plugins/GuildBan/banlist.json` |

示例载荷：

```json
[{"uuid":"069a79f4-44e9-4726-a5be-fca90e38aaf5","name":"Steve","reason":"作弊（飞行）"}]
```

订阅方按周期拉取，用最新名单**整体替换**该来源的记录——对方解封后，这边下一次拉取就会放行。

## 安全提示

**名单是明文传输的。** 任何知道 `域名:端口` 的人，发一个 `GUILDBAN` 的 ping 就能读到名单和理由。

如果这不能接受：

1. 用 `Settings.Broadcast.AccessControl` 限制来源 IP（默认就只允许 `localhost`）；
2. 或者 `Settings.Broadcast.Enabled: false`，只订阅、不发布。

另外：封禁理由里**不要写敏感信息**，它会随名单一起传给所有订阅方。

## 兼容性

- **只支持正版服**（`online-mode=true`）。离线模式按名字算出的 UUID 各服不一致，`check` 会显示"正常"，拦截也会失效。
- 自动读取 **LiteBans** / **AdvancedBan** 的封禁（装了才读），与原版封禁表合并。
- 提示文案都可在 `config.yml` 改。

## 已知限制

- 订阅失败（对方关服、端口不通）**不会刷控制台**，只发给在线管理员；排障时把日志级别调到 `FINE`。
- 没有中心服务器，所以**没有"全网封禁"**：你只认你订阅的那些服。
- 名单明文，见上文。

## 更新记录

### 1.2

- 发布服按连接的实际 IP 检查白名单，默认只允许 IPv4 和 IPv6 回环地址。
- 取消订阅会立即清除该来源的封禁记录。启动或重载时也会清理已退订来源的旧缓存。
- 首次扫描确认本服名单为空后，会发布 `[]`，订阅服据此清除该来源的旧封禁。

### 1.1

- **订阅只需要一串密钥**：没有密码，`/gban share` 生成、`/gban subscribe` 粘贴即可
- 名单同步携带**玩家名 + 理由**，`/gban banlist` 可直接显示 MCID
- 新增 `/gban banlist <页码>`：分页查看全部封禁（每页 5 条）
- 踢出界面显示**理由与来源服务器**，例如"你因「作弊」被 a.example.com:25565 封禁"
- `/gban share` 支持 `域名:端口`（不写端口按 25565），拒绝双重端口
- 订阅失败提示发给在线管理员，不再刷控制台
- `/gban check` 显示封禁理由；新增 `/gban interval` 调整拉取周期
- 名单以**明文 JSON** 传输，可用 `AccessControl` 限制来源 IP

### 1.0

- 首个版本：Paper 26.2+ / Java 25

## 致谢与许可

- 协议设计与命令体系参考了 **[UniBan](https://github.com/Anon-Kitty/UniBan)** 项目（GPL-3.0）
- 本项目为**独立实现**，与 UniBan 的协议**不互通**
- 维护者：**XqNovel**
- 许可：GPL-3.0（见 [LICENSE](LICENSE)）
