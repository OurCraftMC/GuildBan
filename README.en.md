# GuildBan

**Decentralized cross-server ban sharing** · Paper 26.2+ / Java 25

When server A bans a player, server B blocks them too — and the kick screen tells the player
**which server banned them and why**.

No central server, no database, no password: two servers only need to exchange a subscription key.

[中文](README.md) · [OP manual (Chinese)](OP手册.md)

---

## Screenshots

| Command list | Generating a key |
| --- | --- |
| ![Commands](docs/images/help.png) | ![Share key](docs/images/share.png) |

| Ban list | What a blocked player sees |
| --- | --- |
| ![Ban list](docs/images/banlist.png) | ![Kick screen](docs/images/kick.png) |

| Looking up a player |
| --- |
| ![Check player](docs/images/check.png) |

> These are UI previews drawn from the plugin's real output, not live game captures.

---

## Contents

- [Screenshots](#screenshots)
- [Features](#features)
- [Why there is no central server](#why-there-is-no-central-server)
- [Install](#install)
- [Quick start: linking two servers](#quick-start-linking-two-servers)
- [Commands](#commands)
- [Permissions](#permissions)
- [Configuration](#configuration)
- [What players see](#what-players-see)
- [How it works](#how-it-works)
- [Security notes](#security-notes)
- [Compatibility](#compatibility)
- [Known limitations](#known-limitations)
- [Changelog](#changelog)
- [Credits and license](#credits-and-license)

---

## Features

| Feature | Description |
| --- | --- |
| Ban sync | Subscribes to other servers' ban lists and refreshes on a timer |
| Login blocking | Rejects players above the threshold, showing reason and source server |
| Lookup | `/gban check <player>` shows which servers banned them and why |
| Full list | `/gban banlist <page>` paginates every known ban |
| Whitelist | Players who are never blocked by other servers |
| Sources | Vanilla ban list, LiteBans, AdvancedBan |

## Why there is no central server

GuildBan reuses Minecraft's **Server List Ping**: the ban list is smuggled into the server list
response.

- Publisher: answers a ping for the virtual host `GUILDBAN` with the ban list as the MOTD
- Subscriber: pings the publisher periodically and caches the result

No extra port, no API service, no database — only the peer's **game port** has to be reachable.
The tradeoff is that the list travels in **plain text** (see [Security notes](#security-notes)).

## Install

1. Server: **Paper 26.2 or newer**, Java **25**
2. Drop `GuildBan-1.2.jar` into `plugins/`
3. Start the server once to generate `plugins/GuildBan/config.yml`
4. Give yourself OP, or the `guildban.admin` permission

## Quick start: linking two servers

**Step 1 — generate a key on the server that publishes**

```
/gban share a.example.com
```

- The port defaults to **25565**; use `host:port` if your public port differs:

  ```
  /gban share a.example.com:1010
  ```

- Chat prints a clickable key:

  ```
  bWMuZXhhbXBsZS5jb206MjU1NjU=
  ```

The key is just the Base64 of `host:port` — no secrets inside.

**Step 2 — subscribe on the server that pulls**

```
/gban subscribe bWMuZXhhbXBsZS5jb206MjU1NjU=
→ 已添加订阅：a.example.com:25565
```

**Step 3 — verify**

```
/gban status
```

`Subscriptions: 1` and a non-zero synced count means it works.

> Two-way means both sides run `share` and both `subscribe`.
> One-way (B blocks A's bans only) needs just step 1 and 2.

**Note:** the default `AccessControl` only allows `localhost`. Before linking real servers, add the
peer's IP to the whitelist or disable access control:

```yaml
Settings:
  Broadcast:
    AccessControl:
      Enabled: false      # or add the peer IP to Whitelist.IPList
```

## Commands

Main command `/gban`, alias `/gb`. All commands require `guildban.admin`.

| Command | Description |
| --- | --- |
| `/gban check <player>` | Which servers banned this player, and why |
| `/gban status` | Counts, subscriptions and switches |
| `/gban share <host[:port]>` | Generate this server's subscription key |
| `/gban subscribe <key>` | Subscribe to another server |
| `/gban exempt <host[:port]>` | Remove a subscription |
| `/gban interval` | Show the interval and pull once now |
| `/gban interval 20m` | Change the interval (1m ~ 24h) |
| `/gban whitelist add\|remove <player>` | Never block this player |
| `/gban banlist <page>` | Paginated list of all bans (5 per page) |
| `/gban reload` | Reload `config.yml` |

`/gban` or `/gban help` lists them.

## Permissions

| Permission | Default | Purpose |
| --- | --- | --- |
| `guildban.admin` | OP | Use all `/gban` commands |
| `guildban.getnotified` | OP | Receive "player banned elsewhere" and pull-failure notices |
| `guildban.ignore` | none | Bypass bans from other servers |

## Configuration

Full comments live in `plugins/GuildBan/config.yml`; the ones people touch:

| Key | Default | Purpose |
| --- | --- | --- |
| `Settings.WarnThreshold` | `1` | Servers needed to warn staff (0 = off) |
| `Settings.BanThreshold` | `1` | Servers needed to deny login (0 = warn only) |
| `Settings.IgnoreOP` | `true` | OPs bypass blocking (logged only) |
| `Settings.BroadcastWarning` | `false` | Broadcast warnings to everyone |
| `Settings.Broadcast.Enabled` | `true` | Publish this server's list |
| `Settings.Broadcast.ExcludeIfReasonContain` | `['local']` | Skip bans whose reason contains these words |
| `Settings.Broadcast.AccessControl` | on, whitelist `localhost` | Who may pull, and rate limiting |
| `Settings.Tasks.LocalBanListRefreshPeriod` | `1.0` | Local rescan interval (minutes) |
| `Settings.Tasks.SubscriptionRefreshPeriod` | `10.0` | Pull interval (minutes, 1m~24h) |
| `UUIDWhitelist` | `[]` | Players never blocked |

> Run `/gban reload` after editing; no restart needed.

## What players see

A blocked player is disconnected with:

```
你因「作弊（飞行）」被 127.0.0.1:25565 封禁，无法进入本服。
如有疑问，请联系以上服务器管理员
```

Banned by several servers:

```
你因「作弊（飞行）」被 127.0.0.1:25565 等 3 个服务器封禁，无法进入本服。
如有疑问，请联系以上服务器管理员
```

- The first source that has a reason is shown
- Colour codes in reasons are stripped; long reasons are truncated
- Editable via `Message.KickMessage` / `Message.KickFooter`

`/gban banlist` output:

```
GuildBan » 封禁记录 · 第 1/2 页 · 共 7 条
1. Steve · 127.0.0.1:25565 · 作弊（飞行）
2. Alex · 本服 · 破坏建筑
翻页：/gban banlist 2（共 2 页）
```

## How it works

| Item | Value |
| --- | --- |
| Trigger | Server List Ping with handshake host `GUILDBAN` |
| Response | Ban list JSON as the MOTD |
| Fields | `uuid` / `name` (optional) / `reason` |
| Encryption | **None** (plain text) |
| Cache | `plugins/GuildBan/banlist.json` |

Example payload:

```json
[{"uuid":"069a79f4-44e9-4726-a5be-fca90e38aaf5","name":"Steve","reason":"作弊（飞行）"}]
```

Each pull **replaces** that source's records, so unbans propagate on the next refresh.

## Security notes

**The list is plain text.** Anyone who knows `host:port` can send a `GUILDBAN` ping and read every
ban and reason.

If that is not acceptable:

1. Restrict sources with `Settings.Broadcast.AccessControl` (it only allows `localhost` by default);
2. Or set `Settings.Broadcast.Enabled: false` and only subscribe.

Also: never put sensitive text in ban reasons — they travel with the list.

## Compatibility

- **Online-mode servers only** (`online-mode=true`). Offline-mode UUIDs differ per server, so
  `check` reports "normal" and blocking silently fails.
- Reads **LiteBans** / **AdvancedBan** bans automatically when installed, merged with the vanilla list.
- All messages are configurable in `config.yml`.

## Known limitations

- Pull failures are not written to the console; they go to online admins. Set the log level to
  `FINE` when debugging.
- No central server means no global ban list — you only trust the servers you subscribe to.
- Plain-text transport, as described above.

## Changelog

### 1.2

- Publishers check the connecting IP against the whitelist. The default allows only IPv4 and IPv6 loopback addresses.
- Unsubscribing immediately clears bans from that source. Startup and reload also clear cached bans from removed subscriptions.
- When the first scan confirms the local ban list is empty, the publisher sends `[]` so subscribers can clear old bans from that source.

### 1.1

- **A key is all you need** — no password; `/gban share` generates it, `/gban subscribe` pastes it
- Ban sync carries the **player name and reason**, so `/gban banlist` can show the MCID
- New `/gban banlist <page>`: paginated list of every ban (5 per page)
- Kick screen shows the **reason and the source server**
- `/gban share` accepts `host:port` (25565 when omitted) and rejects double ports
- Pull failures go to online admins instead of the console
- `/gban check` shows ban reasons; `/gban interval` adjusts the refresh period
- The list travels as plain **JSON**; restrict sources with `AccessControl`

### 1.0

- First release: Paper 26.2+ / Java 25

## Credits and license

- Protocol design and command structure were inspired by **[UniBan](https://github.com/Anon-Kitty/UniBan)** (GPL-3.0)
- This project is an **independent implementation**; its protocol is **not compatible** with UniBan
- Maintainer: **XqNovel**
- License: GPL-3.0 (see [LICENSE](LICENSE))
