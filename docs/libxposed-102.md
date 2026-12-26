# libxposed API 102 与热重载

本分支以 Sesame-GR 2.1.5 为基线。使用 [libxposed API 102.0.0](https://github.com/libxposed/api) 和[官方服务客户端](https://github.com/libxposed/service)。安装包只包含服务客户端，模块 API 由框架提供。

## 安装和更新

1. 模块 APK 的最低安装版本为 Android 8.0。设备还需要满足所用框架的要求，并支持 API 102 和热重载。
2. 首次从旧版 Xposed 模块升级时，在框架中检查启用状态和作用域，重启需要使用的目标应用。旧版入口无法接收新接口的重载回调。
3. 此后安装同签名的新版本时，模块会请求自动热重载。也可以打开模块主界面，在右上角菜单选择「热重载」，按进程名和 PID 选择目标并确认。只会向已运行且已加载本模块的进程发送请求。
4. 正在切换账号、执行任务或有待执行的子任务时，模块可能拒绝重载。等任务结束后手动重试。如果显示未连接服务，检查框架支持情况和模块启用状态。若新版本无法恢复，重启目标应用。

静态作用域保留支付宝和钉钉。模块处理支付宝主进程及其子进程、钉钉主进程。手动重载只影响选中的进程，其他进程需要分别检查。

## 构建与验证

- 使用 JDK 17、Android SDK Platform 37.0 和 Build Tools 36.0.0。仓库的 Gradle Wrapper 固定使用 Gradle 9.5.1。目标 SDK 保持 34。
- 运行 `./gradlew clean assembleRelease -Pversion=2.1.5-api102`。Windows 使用 `gradlew.bat`。Normal 和 Compatible 两种未签名 APK 分别位于 `app/build/outputs/apk/normal/release/` 与 `app/build/outputs/apk/compatible/release/`。
- 运行 `python3 tools/verify-module.py` 检查两份 APK 的作用域、唯一入口、版本声明及 DEX 类型。GitHub Actions 还执行反射查找、回调语义和生命周期的 JVM 测试。检查流程不需要签名密钥，也不会发布 APK。

## 真机验收清单

- 从旧版切换后冷启动，检查模块菜单和已加载的目标进程列表。
- 空闲时手动重载两次，确认 PID 保持不变、状态正常、同一事件只处理一次。
- 覆盖安装同签名的新版本，观察自动重载和模块版本。检查原有定时任务没有重复执行。
- 有任务在执行时尝试重载，确认旧代仍可工作，待空闲后重试。分别检查两个宿主和子进程，确认重载互不影响。

框架回调语义可查阅 [XposedModuleInterface](https://libxposed.github.io/api/io/github/libxposed/api/XposedModuleInterface.html)。
