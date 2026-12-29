# Pilot 手环版（小米手环 8 Pro）

手环上的 Vela 快应用（RPK），通过小米运动健康与手机 Pilot 通信：查看会话列表、看最后一条回复、发「继续」等快捷语、批准/拒绝工具调用、停止运行。手机端代码在 `src/app/.../wear/`。

## 前提

- 手机已装 Pilot、小米运动健康（已绑定手环）、表盘自定义工具（用于侧载）。
- RPK 包名必须与 Pilot 相同（`io.github.rinceyuan.pilot`），且**签名证书与手机上安装的 Pilot 一致**，否则小米运动健康会拒绝两端通信。`npm run sign` 从 `~/.android/debug.keystore` 导出证书，对应调试版 Pilot；正式版 Pilot 需换成正式签名的 PEM。

## 构建

```powershell
cd wear\miband8pro
npm install
npm run sign    # 生成 sign\debug 与 sign\release（不入库）
npm run build   # 输出 dist\io.github.rinceyuan.pilot.debug.<版本>.rpk
```

## 安装

**在 Pilot 里（推荐）**：Android 构建会把 `dist` 里最新的 RPK 打进 APK（`bundleBandRpk`）。Pilot 菜单 → 手环联动 → 安装/更新手环应用，会直接用表盘自定义工具的蓝牙安装页打开它。手环每次打开会报告版本，旧了会显示「手环应用可更新」。所以改了手环应用要先 `npm run build`，再构建 APK。`npm run build` 会先检查 `bridge.js` 的 `VERSION` 与 `manifest.json` 一致，并清空 `dist`。

**一条命令**：把 RPK 推到手机，并直接用表盘自定义工具的手环 8 Pro 蓝牙安装页打开它，跳过文件选择：

```powershell
.\scripts\install.ps1                      # 本机 adb
.\scripts\install.ps1 -Adb 'ssh a padb'    # 经服务器 a 的远程 adb
```

手机需解锁且亮屏：工具会用保存的 AuthKey 连接手环，必要时重新配对，配对确认框需要点一下。装完重新打开小米运动健康。

手动：把 `dist\*.rpk` 拷到手机 → 强制停止小米运动健康 → 表盘自定义工具 → 工具 → 蓝牙一键安装 → 连接手环 → 选择文件 → 浏览 → Download → 选 RPK → 装完重新打开小米运动健康。
## 使用

1. 手机 Pilot：菜单 → 手环联动 → 打开开关 → 「授权 / 重连」，在小米运动健康的授权页同意。
2. 手环上打开 Pilot（或在手机上点「在手环上打开」）。
3. 可选：开启「需要处理时提醒手环」，会话等待批准/输入时手环会收到通知。

## 说明

- 开启手环联动后，Pilot 以前台服务（通知栏「手环联动运行中」）常驻：从最近任务划掉 Pilot 后手环仍可用，开机或更新后自动恢复（HyperOS 需允许 Pilot 自启动）。
- 手环保存上次的列表，打开时先显示（状态「缓存」），连上手机后刷新；小米运动健康刚重启时通道可能要等约 1 分钟。
- 会话详情显示最后一条回复的末尾；更长时点「查看全文」分页阅读（右滑返回详情）。
- 手机只在最近 5 分钟内收到过手环消息时才主动推送；手环页面每 2 分钟发一次 `ping` 保持推送。
- 手机前台正在看另一个会话时，手环只能查看，不能操作（避免切走手机当前会话）。
- 页面只用 API Level 1 的组件（`list` 而非 `scroll`）。
- 图标 `common/logo.png` 必须是 96×96：启动器按图标自身像素尺寸摆放（192 会占 2×2 四格或被裁），且有圆形蒙版，所以用满幅圆底、圆外透明的 RGBA（同在售应用 miSmash、HyperSchedule-for-Band）。
- 列表和会话详情是同一个页面（右滑从详情返回列表）：手环 8 Pro 上第二个页面发出的消息到不了手机。
