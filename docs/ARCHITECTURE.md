# Architecture & Protocol Notes

本文档概述 **Pilot** Android 客户端的整体分层、实时连接生命周期与关键协议处理策略。

---

## 1. 分层架构

```text
MainActivity (Compose UI Host)
  ├── LoginScreen / SessionListScreen / ui/chat/* (ChatScreen + 5 focused UI modules)
  └── MainViewModel (AndroidViewModel)
        ├── TokenStore               (SharedPreferences + Tink AndroidKeystore AES-256-GCM token encryption,
        │                             cold-start DashboardSnapshot cache, quick phrases, local pins)
        ├── ConnectivityManager      (Default NetworkCallback -> immediate Wi-Fi/5G handoff recovery)
        ├── TaskFeedClient           (Mission Control real-time session/task feed WebSocket)
        ├── CmcApiClient             (REST: environments, sessions, relay tickets, cloud history)
        ├── AhpSessionClient         (AWPS transport, keepalive & frame dispatcher; split with
        │     │                       AhpModels, AhpSessionSubscription & AhpSessionRpc)
        │     ├── HpkeSealer         (Google Tink X25519 + HKDF-SHA256 + AES-256-GCM token sealing)
        │     ├── AhpChunking        (ChunkEncoder >900 KiB outbound + ChunkReassembler inbound)
        │     └── AhpParser          (Snapshot parser + AhpActionReducer + AhpChangesetAndExtParser)
        └── CopilotIslandService     (Foreground service, Live Updates / Super Island, notification actions,
                                      RemoteInput direct reply & cross-host session deep-link notifications)
```

---

## 2. 本地安全与冷启动策略

* **静态加密与备份隔离**：`TokenCipher` 基于 `AndroidKeysetManager` 将 OAuth Token 通过硬件级 Android Keystore 保护的 `AES256_GCM` 密文写入 `oauth_token_enc`（首次读取时自动迁移旧明文 `oauth_token` 并删除），并在 `AndroidManifest.xml` 中同时声明 `allowBackup="false"`、`data_extraction_rules.xml` 与 `backup_rules.xml` 排除所有 `SharedPreferences`。
* **首页秒开与公钥安全**：`TokenStore.saveDashboardSnapshot` 持久化宿主机与会话摘要前会剥离 `encryptionKeys`；若用户在后台静默刷新完成前点击缓存中的会话，`MainViewModel.openSession` 会自动先拉取最新宿主机公钥再发起 HPKE 握手。
* **跨主机状态提醒与系统通知直达**：`computeSessionAttentionUpdates` + `newlyTriggeredAttention` 对比前后轮询/TaskFeed 会话状态，当非当前对话会话从运行态转为 `idle`（`COMPLETED`）或进入等待输入/审批态（`NEEDS_ATTENTION`）时，除同步点亮聊天顶栏、快速切换抽屉与首页列表角标外，若应用处于后台或用户正停留在其他会话中，还会通过 `CopilotIslandService.notifyCrossHostSessionAttention` 推送带 `EXTRA_TARGET_SESSION_ID` 的独立系统通知；点击通知后经 `MainActivity` (`onCreate` / `onNewIntent`) 传入 `MainViewModel.openSessionById` 直接切换至目标会话，并自动消除该会话通知。
* **Release 裁剪与构建**：`release` 构建默认开启 R8 代码混淆/裁剪与资源收缩（APK 约 2.8 MB），并支持通过 `src/keystore.properties` 或 `PILOT_KEYSTORE_*` 环境变量接入自定义签名证书。

---

## 3. 实时连接与重连链路

1. **票据申请**：通过 `CmcApiClient` 请求 `/cmc_internal/api/agents/environments/{id}/connect` 获取 AWPS WebSocket 端点、`access_token`、分组名（`to_host` / `to_client`）以及宿主机的 HPKE 公钥。
2. **可靠 Web PubSub 握手**：
   * 使用 `json.reliable.webpubsub.azure.v1` 子协议建立连接；
   * 捕获 `connected` 帧内的 `connectionId` + `reconnectionToken`，并对所有带 `sequenceId` 的下行帧立即回发 `sequenceAck`；
   * 发送 `{"kind":"capabilities","accepts":["batch"]}` 开启服务端流式合包。
3. **AHP 初始化与端到端鉴权**：
   * `initialize` 协商协议版本并接收服务端 `challenge` 与 `keepAliveTimeoutMs`；
   * `HpkeSealer` 将 OAuth Token 封装为 `copilot-sealed.v1.<keyId>.<base64url>` 并通过 `authenticate` 提交；
   * 后续任意 RPC 遇到 `RPC -32007`（认证过期）时自动重签 `authenticate` 并无感重试一次。
4. **三级断线恢复**：
   * **L1 AWPS 原生续传**：使用保留的 `awps_connection_id` + `awps_reconnection_token` 直接续接未确认帧；
   * **L2 AHP 快速重连**：调用 `/reconnect?client_id=...` + AHP `reconnect(lastSeenServerSeq, subscriptions)` 增量回放遗漏动作；
   * **L3 完整重连**：重新握手并订阅，若遇到 `-32008/-32001` 则先通过 `listSessions` 唤醒一次，仍不存在则平滑降级为云端只读历史视图。

---

## 4. 关键稳定性设计

* **双向 900 KiB 分片**：AWPS 单帧上限为 1 MiB。上行载荷序列化后超过 `921,600` 字节时，`ChunkEncoder` 自动按 `((maxEnvelopeBytes - overhead) / 4) * 3` 切分为多条 `{"kind":"chunk","group_id","seq","total","bytes"}` 帧，每帧独立追踪 `ackId`。
* **超 32 MiB 会话接管**：当 `subscribe` 因完整快照超过 32 MiB 失败时，自动切换为云端历史回填 + 增量 `reconnect` 订阅实时流，并调用 `extensions/readPendingMessages` 恢复宿主机队列中已有的排队/插队指令。
* **流式批合帧**：收到 `kind: "batch"` 帧时，将同频道连续的 `chat/delta` 在 `AhpParser.reduceActionsBatch` 内合并后通过单次 `StateFlow.update` 发布，降低主线程内存抖动与 Compose 重组频率。
* **并发安全与防串话**：`AhpSessionClient` 通过原子 `Subscription(envId, sessionUri, chatUri)` 追踪当前订阅，并在异步历史回填路径使用取消安全的 `runCatchingActive`，确保切换会话时不会发生旧数据覆盖或消息误发。
