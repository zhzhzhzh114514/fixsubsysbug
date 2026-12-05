# SubsysFix · LSPosed 模块（GitHub Actions 编译）

用于遮盖 `com.oplus.subsys` 的启动崩溃循环：

```
java.lang.NoSuchFieldError: No field OPLUS_FEATURE_QOE_DATASTALL_YOUTUBE_LIVE_LITE
  of type Z in class Lcom/oplus/feature/TelephonyFeature;
at com.oplus.subsys.LiteFeaturePlugin.<clinit>(LiteFeaturePlugin.java:39)
at com.oplus.subsys.PluginManager.loadConfigPlugin(PluginManager.java:96)
at com.oplus.subsys.PluginManager.loadPlugins(PluginManager.java:20)
at com.oplus.subsys.SubsystemService.makeComponents(SubsystemService.java:162)
```

## 1. 上传到 GitHub

把本目录 `SubsysFixModule` 里的全部内容（包括隐藏目录 `.github/`）放到一个新仓库的根目录，提交并推到 `main`。

命令行方式：

```bash
git init
git add .
git commit -m "init: subsys crash fix module"
git branch -M main
git remote add origin https://github.com/<你的账号>/<仓库名>.git
git push -u origin main
```

`.github/workflows/build.yml` 必须一并提交，否则 Actions 不会触发。

## 2. 触发编译

- push 到 `main` 自动触发；也可以在仓库 **Actions → Build Xposed Module → Run workflow** 手动触发。
- 首次运行约 3–6 分钟（要下载 Gradle / AGP / SDK）。
- 在运行详情页底部的 **Artifacts** 下载 `SubsysFix-debug`，解压得到 `SubsysFix-debug.apk`。

## 3. 工作流做了什么

| 步骤 | 作用 |
|---|---|
| `actions/setup-java@v4` | JDK 17（AGP 8.5 必须） |
| `android-actions/setup-android@v3` | 装 `platforms;android-34`、`build-tools;34.0.0` |
| `gradle/actions/setup-gradle@v4` | 提供 Gradle 8.7，**不需要提交 gradlew 和 wrapper jar** |
| `gradle :app:assembleDebug` | 出 debug 包（debug key 签名，LSPosed 可正常加载） |
| `unzip -l / unzip -p` | 校验 `assets/xposed_init` 真的被打进 APK，防止"模块不生效" |
| `actions/upload-artifact@v4` | 产物上传，保留 30 天 |

## 4. 安装与启用

1. 手机装 APK（模块本身没有界面，能装即可）。
2. LSPosed 管理器 → 模块 → 启用 **SubsysFix**。
3. 作用域确认只有 `com.oplus.subsys`（Manifest 里已用 `xposedscope` 预设，**不要**勾 system_server）。
4. 重启手机。

验证：

```bash
adb shell ps -A | grep subsys      # PID 稳定，不再 1.3 秒换一个
adb logcat -b crash | grep subsys  # 无 FATAL EXCEPTION
adb logcat | grep SubsysFix        # 出现 "skip bad plugin -> ...LiteFeaturePlugin"
```

## 5. 常见问题

**Q：编译报 `Could not resolve de.robv.android.xposed:api:82`**
库里已配了 `https://api.xposed.info/`。若该站点当天挂了，改成离线：

```bash
curl -fLo app/libs/api-82.jar https://api.xposed.info/de/robv/android/xposed/api/82/api-82.jar
```
然后 `app/build.gradle.kts` 的依赖换成：
```kotlin
compileOnly(files("libs/api-82.jar"))
```

**Q：想要正式签名的 release 包**
本地生成一次 keystore 并作为 repo secret（base64）存起来，在 workflow 里解码到 `release.keystore`，再导出 `KEYSTORE_FILE / KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD` 四个环境变量，执行 `gradle :app:assembleRelease` 即可（`app/build.gradle.kts` 已预留 `signingConfigs.ci`）。同一签名才能覆盖安装升级。

**Q：需要改钩子但不确定方法名**
反编译 `/system_ext/app/SubsystemApp/SubsystemApp.apk`（jadx），确认 `PluginManager.loadConfigPlugin` 的方法名与参数类型；若被混淆就改 `hookAllMethods` 的第二个参数。

**Q：装完还是崩**
先看 `adb logcat | grep SubsysFix`：
- 完全没有日志 → 模块没被加载（作用域/启用状态/SELinux 相关问题）。
- 有 `hook ... failed` → 类名或方法名对不上，按上一条用 jadx 核对。

## 6. 风险

这只是**遮盖**：`LiteFeaturePlugin` 不加载，LiteOs 相关的网络加速 / QoE 配置会缺失，可能表现为部分网络优化功能消失。根因是 APK 与 `oplus-subsystem-service.jar` 版本不同步，仍需官方 OTA 修。回滚：LSPosed 里关掉作用域即可；极端情况用 `magisk --remove-modules` 或音量键进安全模式。
