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
npm run build   # 输出 dist\io.github.rinceyuan.pilot.debug.1.0.0.rpk
```

## 安装

1. 把 `dist\*.rpk` 拷到手机（如 `adb push dist\io.github.rinceyuan.pilot.debug.1.0.0.rpk /sdcard/Download/`）。
2. 强制停止小米运动健康（避免占用手环蓝牙连接）。
3. 表盘自定义工具 → 工具 → 蓝牙一键安装 → 连接手环 → 选择文件 → 浏览 → Download → 选 RPK。
4. 安装完成后重新打开小米运动健康，等待手环重新连上。

## 使用

1. 手机 Pilot：菜单 → 手环联动 → 打开开关 → 「授权 / 重连」，在小米运动健康的授权页同意。
2. 手环上打开 Pilot（或在手机上点「在手环上打开」）。
3. 可选：开启「需要处理时提醒手环」，会话等待批准/输入时手环会收到通知。

## 说明

- 手机只在最近 5 分钟内收到过手环消息时才主动推送；手环页面每 2 分钟发一次 `ping` 保持推送。
- 手机前台正在看另一个会话时，手环只能查看，不能操作（避免切走手机当前会话）。
- 页面只用 API Level 1 的组件（`list` 而非 `scroll`）。
