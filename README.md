# SubsysFix v1.1 · 让 com.oplus.subsys 忽略缺失字段（GitHub Actions 编译）

针对的崩溃：

```
java.lang.NoSuchFieldError: No field OPLUS_FEATURE_QOE_DATASTALL_YOUTUBE_LIVE_LITE
  of type Z in class Lcom/oplus/feature/TelephonyFeature;
  (declaration of 'com.oplus.feature.TelephonyFeature' appears in
   /system_ext/framework/oplus-subsystem-service.jar)
at com.oplus.subsys.LiteFeaturePlugin.<clinit>(LiteFeaturePlugin.java:39)
at com.oplus.subsys.PluginManager.loadConfigPlugin(PluginManager.java:96)
at com.oplus.subsys.PluginManager.loadPlugins(PluginManager.java:20)
at com.oplus.subsys.SubsystemService.makeComponents(SubsystemService.java:162)
```

## v1.1 和 v1 的区别

| | v1 | v1.1 |
|---|---|---|
| 拦截方式 | 按类名 `LiteFeaturePlugin` 硬跳过 | 按**错误类型**（`NoSuchFieldError` / `NoSuchMethodError` / `NoClassDefFoundError`）识别并降级 |
| 覆盖面 | 只治这一个插件 | 任何“字段/方法/类缺失”导致的插件加载失败都会被忽略 |
| 隔离层级 | 插件层 + 进程层 | **单插件 → 整表 → 进程** 三层，前一层失败不影响下一层继续加载 |
| 日志 | 只写 `skip bad plugin` | 打印 `忽略缺失符号 @ PluginManager#loadConfigPlugin -> 缺失字段: ...` |

核心逻辑：不硬编码类名，而是把 `loadConfigPlugin` 改成“执行原方法 + try/catch”，捕获到符号缺失就返回 null（等价于“这个可选开关不存在，按关闭处理”），异常不再向上冒泡到 `SubsystemService`。

## 关于“忽略缺失字段”的边界（必须知道）

**Xposed 不能凭空给已加载的框架类补一个不存在的静态字段。** 字节码里是一次 `sget-boolean` 常量池解析，失败发生在 `LiteFeaturePlugin.<clinit>` **内部**，没有可以 hook 的方法边界，也没有可替换的调用点。

所以运行时的“忽略”准确含义是：

- 该开关按 **false** 处理 → 依赖它的 `LiteFeaturePlugin` 整个不加载（LiteOs、QoE 数据停滞（YouTube 直播）相关优化缺失）；
- 其余子系统组件、其余插件正常初始化，进程不再崩溃重启。

**如果你要的是“字段当成 false 但插件其余功能照常运行”**，只能改 dex：把 `LiteFeaturePlugin` 里那行

```smali
sget-boolean vX, Lcom/oplus/feature/TelephonyFeature;->OPLUS_FEATURE_QOE_DATASTALL_YOUTUBE_LIVE_LITE:Z
```

替换为

```smali
const/4 vX, 0x0
```

再用 apktool 回编、签名，替换 `/system_ext/app/SubsystemApp/SubsystemApp.apk`（签名与系统不一致，需要 Magisk 模块镜像挂载 + 签名校验补丁，风险高、易 bootloop）。这条路线不建议在 CI 上做，也不建议普通用户操作。

## 1. 推到 GitHub 编译

```bash
git init
git add .
git commit -m "subsys fix v1.1"
git branch -M main
git remote add origin https://github.com/<账号>/<仓库>.git
git push -u origin main
```

- push 到 `main` 自动触发，或 **Actions → Build Xposed Module → Run workflow**。
- 首次约 3–6 分钟，Artifacts 里下载 `SubsysFix-1.1-debug`，解压得到 `SubsysFix-1.1-debug.apk`。
- 已加了 `concurrency`：同分支新推送会取消旧任务，避免出现 “couldn't find remote ref” 那种 checkout 失败。

## 2. 安装

1. 装 APK → LSPosed 启用 **SubsysFix** → 作用域只留 `com.oplus.subsys`（Manifest 已用 `xposedscope` 预设）→ 重启。
2. **装过 v1 的话先卸载再装**：每次 CI 跑在全新 runner 上，AGP 自动生成的 debug 签名各不相同，无法覆盖安装。

## 3. 验证

```bash
adb shell ps -A | grep subsys        # PID 稳定，不再 1.3 秒换一个
adb logcat -b crash | grep subsys    # 无 FATAL EXCEPTION
adb logcat | grep SubsysFix          # 关键行：
#   SubsysFix: hooked PluginManager#loadConfigPlugin
#   SubsysFix: 忽略缺失符号 @ PluginManager#loadConfigPlugin -> 缺失字段: No field OPLUS_FEATURE_QOE_DATASTALL_YOUTUBE_LIVE_LITE ...
```

若只看到 `hook xxx failed` 或完全没有 `SubsysFix` 行：

- 无任何日志 → 模块未加载（查启用状态 / 作用域 / 是否勾到了 system_server）。
- `class not found` → 类名被混淆，用 jadx 打开 `SubsystemApp.apk` 核对 `PluginManager` 的真实包名与方法名。

## 4. 依赖源故障兜底

`settings.gradle.kts` 用的是 `https://api.xposed.info/`。若该站点不可用：

```bash
mkdir -p app/libs
curl -fLo app/libs/api-82.jar https://api.xposed.info/de/robv/android/xposed/api/82/api-82.jar
```
把 `app/build.gradle.kts` 的 `compileOnly("de.robv.android.xposed:api:82")` 换成 `compileOnly(files("libs/api-82.jar"))`。

## 5. 风险

遮盖式方案，不修复根因（APK 与 `oplus-subsystem-service.jar` 版本不同步），官方 OTA 才是最终解。回滚：LSPosed 关闭作用域即可；极端情况 `magisk --remove-modules` 或音量键进安全模式。
