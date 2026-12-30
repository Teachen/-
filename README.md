# 明刻 ClearMoment

一个面向 Android 的数字健康与屏幕时间自律 App：当同一应用连续处于前台达到阈值时，发送一条温和提醒，给出“一句清醒视角的点拨 + 两个可执行安排”。AI 不可用时自动保留本地建议。

当前仓库中的 `com.twentyminutes.supervisor` 是技术开发期内标识，为保留真机配置和稳定升级暂不直接改动。正式商店的 applicationId 会在确定开发者域名、签名主体和首发市场后一次性冻结；相关清单见 [上架准备](docs/STORE_READINESS.md)。

## 已实现

- 默认监督所有用户安装且可启动的应用，可逐项关闭；系统组件、桌面和 App 自身自动排除。
- 默认 20 分钟，可在 5–60 分钟内全局调整；每次达到间隔会继续提醒。
- 离开应用 2 分钟内返回会续接同一会话，离开时间不累计；超过 2 分钟或锁屏会开启新会话。
- 使用 Android UsageEvents 持久事件流回放前台切换与锁屏事件，并把会话检查点写入本机；进程被冻结或重启后会从上次检查点补算，不再假设最后打开的应用一直持续数小时。
- 对会冻结普通前台服务的厂商系统，使用“后台不受电池限制 + 每分钟精确闹钟”双重唤醒保险；闹钟唤醒后对账历史事件并触发当前提醒，不补发一串过期提醒。
- Realme/OPPO 等 ColorOS 系统还需要在应用详情中单独开启“允许后台活动”和“自启动”；未确认前首页和常驻通知会明确显示“尚未生效”，不会假装正在监督。
- 新增“应用使用时长”页，直接读取 Android 当天的 UsageStats 聚合数据，展示抖音、微信等每个可启动应用的总前台时长；即使明刻没有持续运行，系统记录也不会丢失。
- 首页支持无限期、30 分钟和 60 分钟暂停；恢复后从零开始计时。
- 到点立即显示本地建议，同时请求 OpenAI 兼容的 Chat Completions 接口；8 秒内返回合法结果时静默更新。
- 每条提醒最多尝试 3 次模型请求；“换一组”先给本地替代项，再消耗剩余 AI 额度。
- 到点使用系统闹钟音频流的提示音、振动和高优先级顶部横幅建立感知；通知静音时仍会走独立的闹钟音量。点击横幅直接进入独立的“停一下”建议页，查看一句点拨和两个时间安排。
- 建议页支持原地换一组和本轮暂静；AI 结果返回后会直接更新当前页面。静音、勿扰和厂商悬浮通知设置仍由系统控制。
- 最多 3 条自由文本个人目标。每次请求只发送应用显示名、系统声明的应用类别、本地时间、时长、阈值、目标和上一组建议。
- API Key 通过 Android Keystore 支持的 AES-GCM 加密保存在本机；没有自建后端、账号或遥测。
- 最近 30 天提醒元数据保存在 Room 中，不保存提示词、目标副本或生成正文。

## 构建

需要 Android SDK Platform 37、Build Tools 36 和 JDK 17 或更高版本。本项目使用 Android Studio 自带的 JBR 构建：

```powershell
$env:JAVA_HOME = 'D:\ProjectData\AndroidStudio\jbr'
$env:ANDROID_HOME = 'C:\Users\27957\AppData\Local\Android\Sdk'
.\gradlew.bat :app:assembleDebug
```

调试 APK：

```text
app/build/outputs/apk/debug/app-debug.apk
```

安装到已连接设备：

```powershell
& "$env:ANDROID_HOME\platform-tools\adb.exe" install -r .\app\build\outputs\apk\debug\app-debug.apk
```

## 首次使用

1. 授予“使用情况访问”和通知权限；建议同时允许不受电池优化限制。
2. 填写 HTTPS 服务地址、模型名和个人 API Key，点“测试并保存”。服务必须兼容 OpenAI Chat Completions，并能返回要求的 JSON 结构。
3. 可选填写最多 3 条目标，然后开始监督。
4. 首页可暂停监测；应用页可排除导航、通话等不应触发提醒的应用。

服务地址只需要填到 API 版本根路径，例如 `https://api.example.com/v1`；如果已经指向 `/chat/completions`，App 不会再重复拼接。

## 验证

```powershell
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:connectedDebugAndroidTest
.\gradlew.bat :app:lintDebug
```

- 单元测试覆盖连续会话状态机、宽限、锁屏、阈值变更、暂静、模型 JSON 校验和本地降级。
- 仪器测试在 API 37 模拟器上验证首页、设置、应用列表和历史页。
- 不同厂商的后台保活、真实锁屏通知、开机恢复和前台应用识别仍需在目标实体手机上验收。

## 发布边界

这是个人侧载 MVP。它使用 `QUERY_ALL_PACKAGES` 与 Android 14+ 的 `specialUse` 前台服务类型，以便完整列出受监督应用并持续识别前台会话。Google Play 对这两类能力有额外政策审查，因此公开上架前必须重新评估权限和商店合规。
