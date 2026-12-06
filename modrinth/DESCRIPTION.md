[Modrinth](https://modrinth.com/plugin/cryptpacket)
|
[CurseForge](https://curseforge.com/minecraft/mc-mods/cryptpacket)
|
[Github](https://github.com/siiart/CryptPacket)

# CryptPacket

Authenticated encryption between Minecraft Java clients and servers.

CryptPacket exchanges keys at login, by default with a post-quantum X25519+ML-KEM-768 hybrid, then encrypts and authenticates every packet.
It is meant to be stronger than Java Edition's own encryption, which relies on RSA-1024 and cannot detect tampering.

Players without the mod can still join, unless the server turns on `require-encryption`.

## How it works

- The handshake is [Noise NX](https://noiseprotocol.org/) with X25519 and SHA-256. Records are sealed with ChaCha20-Poly1305 or AES-256-GCM.
- The server proves who it is with a signature over the handshake: ML-DSA-65 by default, which a quantum computer cannot forge. Ed25519, or both, can be chosen in the server config.
- With the hybrid, traffic recorded today stays secret as long as either X25519 or ML-KEM holds.
- It runs in the login phase, with login plugin messages (`cryptpacket:hello`, `cryptpacket:handshake`). The server software itself never sees it; once it is done, every packet is sealed in a record.
- The client pins the server's identity key (its signature keys) on first use, like SSH. After that, a man in the middle cannot swap the key unnoticed. The first connection is only as safe as your check of the fingerprint. A server has one identity for all suites, so adding a suite does not ask players to approve anything.
- A client or server that does not know CryptPacket answers "not understood" and the connection continues as normal.
- A pinned server that stops encrypting is refused by the client, so downgrading is not silent. Only the player can allow it, and the choice ends when the server encrypts again.
- Paper, Spigot and BungeeCord have no login-phase API, so the plugin installs a small Netty handler in front of each connection. If hooking fails, logins continue unencrypted, or are refused when `require-encryption` is on.
- A server plugin that cannot start (a mistake in the config, a damaged key file) refuses every login. Logins continue unencrypted only if the config can still be parsed and `require-encryption` is `false` or not set. A Fabric or NeoForge server stops instead of refusing logins, in the same cases.

## What you need

**Mods**: the same jar works on the client and on a dedicated server.

| Loader | Minecraft | Java | File | Also needs |
| --- | --- | --- | --- | --- |
| Fabric | 1.21 - 1.21.11 | 21+ | `cryptpacket-fabric-<version>+1.21.jar` | Fabric Loader 0.20.1+, Fabric API |
| Fabric | 26.1 - 26.3 | 25+ | `cryptpacket-fabric-<version>+26.jar` | Fabric Loader 0.20.1+, Fabric API |
| NeoForge | 1.21 - 1.21.11 | 21+ | `cryptpacket-neoforge-<version>+1.21.jar` | NeoForge 21.0 - 21.11 |
| NeoForge | 26.1 - 26.3 | 25+ | `cryptpacket-neoforge-<version>+26.jar` | NeoForge 26.1 - 26.3 |

**Server plugins:**

| Server | Minecraft | Java | File |
| --- | --- | --- | --- |
| Bukkit servers (Paper, Spigot, Folia) | 1.17 - 26.3 | 17+ | `cryptpacket-bukkit-<version>.jar` |
| Velocity | Players on 1.13+ | 21+ | `cryptpacket-velocity-<version>.jar` |
| BungeeCord, Waterfall | Players on 1.13+ | 21+ | `cryptpacket-bungee-<version>.jar` |

Install a plugin on the server or proxy that players connect to. Do not put it on a backend that only a proxy connects to.

## For players

1. Put the mod jar for your loader and Minecraft version in `mods/`.
2. Join a server that runs CryptPacket. Its key fingerprint is pinned the first time, and the F3 screen shows `CryptPacket: encrypted (<suite>)`.
3. If the server later presents a different key, the connection is refused. The disconnect screen offers "Trust the new key..." behind a confirmation. Accept only a fingerprint the server operator announced. If a pinned server stops encrypting, the connection is refused too; "Join without encryption..." on that screen lets you in behind a warning, and after that you are not asked again until the server encrypts again.
4. Optionally, open the settings with the "CryptPacket" button on the server list (or from Mod Menu on Fabric, or the Config button of the Mods screen on NeoForge): turn encryption off, or choose which key exchanges to accept (X25519+ML-KEM-768, which servers use as standard, X25519, X25519+ML-KEM-1024). The server decides the cipher used and the priority order. A server that offers only suites you turned off is refused.

In the server list, a server that supports CryptPacket has blue ping bars. Hover over them: the line below the ping time says "CryptPacket (verified)" if the server named a key you have saved for that address, and "CryptPacket (unverified)" otherwise. Neither is a guarantee, because anyone can copy a fingerprint into a ping; the key is checked when you join.

Pins are stored in `config/cryptpacket/trust.json`.

![f3](https://cdn.modrinth.com/data/cached_images/78b462cf9affdeed881609ce42668ce6344cdc65.png)

![server list](https://cdn.modrinth.com/data/cached_images/b1c980598ac85e18c4d1c2f4f9d1b0a72202fe10_0.webp)

![settings](https://cdn.modrinth.com/data/cached_images/36fae90037e43ccc92a8acb01d74d5a22394d756.png)

## For server owners

1. Put the jar in `plugins` (a plugin) or in `mods` (a Fabric or NeoForge server; Fabric also needs Fabric API), and start the server.
2. The log shows the key fingerprint. `/cryptpacket` (permission `cryptpacket.admin`) prints it again; a Fabric or NeoForge server has no command, so read the log. Publish it so players can compare.
3. Optionally edit the config and restart:

```yaml
# Suites offered to clients, in order of preference.
suites:
  - noise-nxhfs-25519+mlkem768-chachapoly-sha256  # post-quantum hybrid
  - noise-nx-25519-chachapoly-sha256
  - noise-nxhfs-25519+mlkem1024-chachapoly-sha256  # used if a player turned the two above off

# Signature algorithm of the server's identity: ml-dsa-65, ed25519, or ml-dsa-65+ed25519.
# Read only when keys/identity.key is created; if the file exists, its keys are kept (with a warning).
# To switch: delete keys/identity.key and restart. Every player is then asked to approve the new key.
identity: ml-dsa-65

# Disconnect clients that do not support CryptPacket.
require-encryption: false

# Let CryptPacket clients show in their server list that this server supports it (blue ping bars).
show-in-server-list: true
```

(Velocity uses `plugins/cryptpacket/config.toml` and a Fabric or NeoForge server `config/cryptpacket/server.toml`, with the same four keys.)

`identity` is the signature algorithm with which the server proves who it is: `ml-dsa-65` (the default, quantum-resistant), `ed25519`, or `ml-dsa-65+ed25519`. With both, the server signs every login twice, and a client accepts the server only if both signatures are valid. ML-DSA-65 adds about 5.3 KB to the server's message in every login (a 1.9 KB public key and a 3.3 KB signature), Ed25519 about 0.1 KB. Packets after the login are not affected.

Keep the files in `keys/` private. Replacing the key makes every client that pinned the old one ask its player to approve the new fingerprint.

`show-in-server-list` adds the server's key fingerprint to the answer to every server list ping, so anyone who pings the server can see that it runs CryptPacket and recognise the same server under another address. Set it to `false` to keep the server out of it; players then see ordinary green bars.

The PROXY protocol (HAProxy and other load balancers) can be enabled on Velocity, Paper and BungeeCord.

## Server configuration

| Server side | Config | Keys |
| --- | --- | --- |
| Velocity | `plugins/cryptpacket/config.toml` | `plugins/cryptpacket/keys/` |
| Bukkit servers (Paper, Spigot, Folia) | `plugins/CryptPacket/config.yml` | `plugins/CryptPacket/keys/` |
| BungeeCord | `plugins/CryptPacket/config.yml` | `plugins/CryptPacket/keys/` |
| Fabric / NeoForge server | `config/cryptpacket/server.toml` | `config/cryptpacket/keys/` |

**Suites**:

| Suite id | Key exchange | Cipher |
| --- | --- | --- |
| `noise-nxhfs-25519+mlkem768-chachapoly-sha256` | X25519 + ML-KEM-768 | ChaCha20-Poly1305 |
| `noise-nxhfs-25519+mlkem768-aesgcm-sha256` | X25519 + ML-KEM-768 | AES-256-GCM |
| `noise-nx-25519-chachapoly-sha256` | X25519 | ChaCha20-Poly1305 |
| `noise-nx-25519-aesgcm-sha256` | X25519 | AES-256-GCM |
| `noise-nxhfs-25519+mlkem1024-chachapoly-sha256` | X25519 + ML-KEM-1024 | ChaCha20-Poly1305 |
| `noise-nxhfs-25519+mlkem1024-aesgcm-sha256` | X25519 + ML-KEM-1024 | AES-256-GCM |

Clients accept all six by default. A config file that already exists is not changed. The hybrid suites are Noise `NXhfs`: the extension's `e1` and `ekem1` tokens carry an ML-KEM public key and ciphertext, which adds about 1.2 KB (ML-KEM-768) or 1.6 KB (ML-KEM-1024) to each direction of every login. Packets after the login are the same size with every suite. ML-KEM and the signatures come from Bouncy Castle (bundled), because Java 21 has no ML-KEM and Java 17 no ML-DSA.

New key files are readable only by their owner (mode `rw-------`; on Windows the ACL is reduced to the creating user). Files created by an earlier build keep their old permissions, so tighten them yourself.

## Limits

- Closing a connection is not authenticated. Someone on the path can end a connection early, as they always could with a TCP reset. They cannot alter, reorder or inject data.
- Each packet is its own record (2 bytes length + 16 bytes tag), which costs a little bandwidth and CPU.
- The identity is only as strong as the signature. With the default `ml-dsa-65`, or with both, it holds against a quantum computer; with `identity: ed25519` alone, a large quantum computer could forge it. The signature keys do not change on their own, and a stolen `keys/identity.key` lets anyone pose as the server until it is replaced.
- The hybrid handshake follows a Noise extension that is not final (KEM-based hybrid forward secrecy, revision 1) and publishes no test vectors.
- Encryption protects data in transit. It does not replace Mojang authentication or a firewall.

## Links

- Source and issues: https://github.com/siiart/CryptPacket
- Full documentation (all options, verified versions, how to build): [README](https://github.com/siiart/CryptPacket#readme)

## License

Copyright (C) 2026 siiart. GPL-3.0-only.

&nbsp;

&nbsp;

---

# 日本語

Minecraft Java版のクライアントとサーバーの間の通信を、認証付き暗号で保護します。

CryptPacket はログイン時に鍵を交換し（既定では耐量子の X25519+ML-KEM-768 ハイブリッド方式）、以降のすべてのパケットを暗号化して、改ざんを検出できるようにします。
RSA-1024 に頼り、改ざんを検出できない Java版標準の暗号化より、強固な保護を目指しています。

サーバーが `require-encryption` を有効にしていなければ、mod を入れていないプレイヤーも参加できます。

## 仕組み

- ハンドシェイクは、X25519 と SHA-256 を使う [Noise NX](https://noiseprotocol.org/) です。通信は ChaCha20-Poly1305 または AES-256-GCM で暗号化します。
- サーバーは、ハンドシェイクへの署名で本人であることを示します。既定は ML-DSA-65 で、量子計算機でも偽造できません。サーバーの設定で Ed25519 や、その両方も選べます。
- ハイブリッド方式では、X25519 と ML-KEM のどちらか一方が破られなければ、いま記録された通信は秘密のまま保たれます。
- ログインの段階で、ログインプラグインメッセージ（`cryptpacket:hello`、`cryptpacket:handshake`）を使って実行します。サーバー本体はこのやり取りを関知しません。完了後は、すべてのパケットが暗号化レコードに包まれます。
- SSH と同じように、クライアントは初回の接続でサーバーの身元の鍵（署名用の鍵）をピン留めします。以降は、中間者が気づかれずに鍵をすり替えることはできません。初回の安全性は、指紋を確認するかどうかにかかっています。サーバーの身元は全方式で 1 つなので、方式を追加してもプレイヤーに承認を求めることはありません。
- CryptPacket を知らないクライアントやサーバーは「理解できない」と応答し、通常どおり接続が続きます。
- ピン留め済みのサーバーが暗号化しなくなった場合は、クライアントが接続を拒否します。気づかないうちに平文へ切り替わることはありません。許可できるのはプレイヤー本人だけで、サーバーが再び暗号化すると許可は取り消されます。
- Paper、Spigot、BungeeCord にはログイン段階の API がないため、プラグインが各接続の手前に小さな Netty ハンドラーを入れます。この仕込みに失敗した場合は暗号化なしでログインが続き、`require-encryption` が有効なら拒否します。
- サーバー側のプラグインが起動できないとき（設定の誤り、鍵ファイルの破損など）は、すべてのログインを拒否します。設定ファイルを解析できて、`require-encryption` が `false` か未指定の場合に限り、暗号化なしでログインが続きます。Fabric サーバーと NeoForge サーバーでは、同じ場合にログインを拒否する代わりにサーバーが停止します。

## 必要なもの

**mod**: 同じ jar をクライアントでも専用サーバーでも使えます。

| ローダー | Minecraft | Java | ファイル | ほかに必要なもの |
| --- | --- | --- | --- | --- |
| Fabric | 1.21〜1.21.11 | 21 以上 | `cryptpacket-fabric-<version>+1.21.jar` | Fabric Loader 0.20.1 以上、Fabric API |
| Fabric | 26.1〜26.3 | 25 以上 | `cryptpacket-fabric-<version>+26.jar` | Fabric Loader 0.20.1 以上、Fabric API |
| NeoForge | 1.21〜1.21.11 | 21 以上 | `cryptpacket-neoforge-<version>+1.21.jar` | NeoForge 21.0〜21.11 |
| NeoForge | 26.1〜26.3 | 25 以上 | `cryptpacket-neoforge-<version>+26.jar` | NeoForge 26.1〜26.3 |

**サーバープラグイン**:

| サーバー | Minecraft | Java | ファイル |
| --- | --- | --- | --- |
| Bukkit 系サーバー（Paper、Spigot、Folia） | 1.17 〜 26.3 | 17 以上 | `cryptpacket-bukkit-<version>.jar` |
| Velocity | 1.13 以降のプレイヤー | 21 以上 | `cryptpacket-velocity-<version>.jar` |
| BungeeCord、Waterfall | 1.13 以降のプレイヤー | 21 以上 | `cryptpacket-bungee-<version>.jar` |

プラグインは、プレイヤーが接続する先のサーバーかプロキシに入れてください。プロキシからしか接続されないバックエンドサーバーには入れないでください。

## プレイヤー向け

1. 使っているローダーと Minecraft のバージョンに合う mod の jar を `mods/` に入れます。
2. CryptPacket を導入したサーバーに参加します。初回に鍵の指紋が記憶（ピン留め）され、F3 画面に `CryptPacket: encrypted (<方式>)` と表示されます。
3. 後でサーバーが別の鍵を提示した場合は、接続を拒否します。切断画面の「Trust the new key...」から、確認を経て承認できます。サーバー管理者が告知した指紋の場合だけ承認してください。ピン留め済みのサーバーが暗号化しなくなった場合も接続を拒否します。それでも参加したい場合は、切断画面の「暗号化せずに参加…」（英語表示では「Join without encryption...」）を押し、警告を確認して参加します。一度参加すると、サーバーが再び暗号化するまで確認は表示されません。
4. 必要に応じて、サーバー一覧の「CryptPacket」ボタン（Fabric では Mod Menu から、NeoForge では Mods 画面の「Config」ボタンからも）で設定を開けます。暗号化をオフにしたり、受け付ける鍵交換方式（サーバーが標準で使う X25519+ML-KEM-768、X25519、X25519+ML-KEM-1024）を選んだりできます。使用される暗号と優先順位は、サーバー側が決めます。オフにした方式しか提示しないサーバーには接続しません。

サーバー一覧では、CryptPacket に対応したサーバーの ping のアンテナが青くなります。重ねると、ping 値の下に「CryptPacket (検証済み)」か「CryptPacket (未検証)」と出ます。検証済みは、そのアドレスに保存済みの鍵をサーバーが名乗っている場合です。どちらも保証ではなく（指紋は誰でも ping の応答に写せます）、鍵の確認は参加するときに行います。

ピン留めした鍵は `config/cryptpacket/trust.json` に保存されます。

![f3](https://cdn.modrinth.com/data/cached_images/78b462cf9affdeed881609ce42668ce6344cdc65.png)

![server list](https://cdn.modrinth.com/data/cached_images/b1c980598ac85e18c4d1c2f4f9d1b0a72202fe10_0.webp)

![settings](https://cdn.modrinth.com/data/cached_images/36fae90037e43ccc92a8acb01d74d5a22394d756.png)

## サーバー管理者向け

1. jar を `plugins`（プラグイン）か `mods`（Fabric / NeoForge サーバー。Fabric では Fabric API も必要）に入れて、サーバーを起動します。
2. ログに鍵の指紋が表示されます。`/cryptpacket`（権限 `cryptpacket.admin`）でも確認できます（Fabric サーバーと NeoForge サーバーにはコマンドがないので、ログを見てください）。プレイヤーが照合できるように公開してください。
3. 必要に応じて設定を編集し、再起動します。

```yaml
# クライアントに提示する方式（優先順）
suites:
  - noise-nxhfs-25519+mlkem768-chachapoly-sha256  # 耐量子ハイブリッド
  - noise-nx-25519-chachapoly-sha256
  - noise-nxhfs-25519+mlkem1024-chachapoly-sha256  # 上の 2 つをオフにしたプレイヤーが使う

# 署名に使用する方式: ml-dsa-65、ed25519、ml-dsa-65+ed25519
# keys/identity.key を作るときだけ読まれます。ファイルがあるときは、その中の鍵を使い続けます（警告を出します）
# 方式を切り替えるには、keys/identity.key を削除して再起動してください。すべてのプレイヤーに新しい鍵の承認が求められます
identity: ml-dsa-65

# CryptPacket 非対応のクライアントを切断する
require-encryption: false

# サーバー一覧の ping で、CryptPacket に対応していることをクライアントに知らせる（青いアンテナ）
show-in-server-list: true
```

（Velocity では `plugins/cryptpacket/config.toml`、Fabric サーバーと NeoForge サーバーでは `config/cryptpacket/server.toml` に同じ 4 項目を書きます。）

`identity` は、サーバーが本人であることを示す署名の方式です。`ml-dsa-65`（既定、耐量子暗号）、`ed25519`、`ml-dsa-65+ed25519` から選びます。両方選ぶと、サーバーはログインのたびに 2 つの署名を付けて送り、クライアントは両方の署名が正しいときだけサーバーを本物と認めます。ML-DSA-65 では、ログインのたびにサーバーのメッセージが約 5.3 KB（公開鍵 1.9 KB、署名 3.3 KB）増えます。Ed25519 では約 0.1 KB です。ログイン後のパケットには影響しません。

`keys/` の中のファイルは公開しないでください。鍵を入れ替えると、以前の鍵をピン留めしたクライアントでは、プレイヤーが新しい指紋を承認するまで接続できません。

`show-in-server-list` は、ping の応答にサーバーの鍵の指紋を入れます。そのため ping できる人なら誰でも、そのサーバーが CryptPacket を使っていることと、別のアドレスで公開した同じサーバーであることが分かります。知られたくない場合は `false` にしてください（プレイヤーには通常の緑のアンテナが表示されます）。

Velocity・Paper・BungeeCord の PROXY protocol（HAProxy などのロードバランサー）と併用できます。

## サーバーの設定

| サーバー側 | 設定ファイル | 鍵 |
| --- | --- | --- |
| Velocity | `plugins/cryptpacket/config.toml` | `plugins/cryptpacket/keys/` |
| Bukkit 系サーバー（Paper、Spigot、Folia） | `plugins/CryptPacket/config.yml` | `plugins/CryptPacket/keys/` |
| BungeeCord | `plugins/CryptPacket/config.yml` | `plugins/CryptPacket/keys/` |
| Fabric / NeoForge サーバー | `config/cryptpacket/server.toml` | `config/cryptpacket/keys/` |

**方式**:

| 方式の ID | 鍵交換 | 暗号 |
| --- | --- | --- |
| `noise-nxhfs-25519+mlkem768-chachapoly-sha256` | X25519 + ML-KEM-768 | ChaCha20-Poly1305 |
| `noise-nxhfs-25519+mlkem768-aesgcm-sha256` | X25519 + ML-KEM-768 | AES-256-GCM |
| `noise-nx-25519-chachapoly-sha256` | X25519 | ChaCha20-Poly1305 |
| `noise-nx-25519-aesgcm-sha256` | X25519 | AES-256-GCM |
| `noise-nxhfs-25519+mlkem1024-chachapoly-sha256` | X25519 + ML-KEM-1024 | ChaCha20-Poly1305 |
| `noise-nxhfs-25519+mlkem1024-aesgcm-sha256` | X25519 + ML-KEM-1024 | AES-256-GCM |

クライアントは、既定で 6 方式すべてを受け付けます。すでにある設定ファイルは変更されません。ハイブリッド方式は Noise の `NXhfs` です。拡張仕様の `e1` と `ekem1` で ML-KEM の公開鍵と暗号文を運ぶため、ログインのたびに、送受信それぞれが約 1.2 KB（ML-KEM-768）または約 1.6 KB（ML-KEM-1024）増えます。ログイン後のパケットの大きさは、どの方式でも同じです。ML-KEM と署名は、Java 21 に ML-KEM がなく、Java 17 に ML-DSA がないため、同梱の Bouncy Castle を使います。

新しく作る鍵ファイルは、所有者だけが読めます（モード `rw-------`。Windows では、作成したユーザーだけに ACL を絞ります）。以前のビルドで作ったファイルは元の権限のままなので、必要に応じて自分で制限してください。

## 制限

- 接続の切断は認証されません。通信経路上の第三者は、TCP のリセットと同じように接続を途中で終わらせることはできます。ただし、データの改ざん、順序の入れ替え、挿入はできません。
- パケットごとに 1 レコードになるため（長さ 2 バイトとタグ 16 バイト）、通信量と CPU の負担が少し増えます。
- 本人確認の強さは署名しだいです。既定の `ml-dsa-65`（または両方）なら量子計算機にも耐えます。`identity: ed25519` だけにした場合は、大規模な量子計算機なら偽造できる可能性があります。署名用の鍵は自動では変わりません。`keys/identity.key` が盗まれると、鍵を入れ替えるまで、誰でもそのサーバーになりすませます。
- ハイブリッド方式のハンドシェイクは、まだ確定していない Noise の拡張仕様（KEM-based hybrid forward secrecy、リビジョン 1）に従っています。この仕様にテストベクタはありません。
- 暗号化が守るのは通信中のデータです。Mojang の認証やファイアウォールの代わりにはなりません。
