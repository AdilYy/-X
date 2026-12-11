# X 模块工程约定

- 语言：全部 Kotlin，不新增 Java 源文件。
- UI：只用 MIUIX 0.9.5-rc06，统一使用 Maven 组件及 `miuix-icons-symbol`；新增页面沿用本项目 `XTheme` + `XComponents` 的 `XTopBar` / `XPage` / `group` 规范，设置行优先用 Miuix Preference / BasicComponent，不引 Material3、不写 XML 布局。
- 更新日志：每次功能新增、优化或修复都同步维护 `ui/Changelog.kt` 与 `site/docs/changelog.md`，只写本次变化，不写日期；同版调整补入当前条目，新版本追加到最前。版本卡片和功能列表的摘要统一单行，超长省略，完整说明在展开内容或详情中阅读；包括「红包详情增强」在内，不为单项预留多行。
- 图标：导航、功能及设置图标集中维护在 `XIcons` / `FeatureIcons`，按实际图形核对语义；主页用房屋、重启用循环箭头等，不以相似英文名直接替换，新版符号升级后复核所有使用位置。
- 注释：只写「这个功能是什么」，不写原因、过程、设计权衡、坑、待办、版本历史。
- 测试：统一执行 `tools/test-debug.sh`（默认 `:app:assembleDebug` + `:app:testDebugUnitTest`，`--offline`）；明确不打包时使用 `tools/test-debug.sh --tests-only`，只编译并跑 debug 单测，不生成 APK。
- 装机：每次 Debug 构建及要求的校验成功后，只 ADB 覆盖安装到 132（`192.168.0.132:5555`）；每次 Release（re 包）构建及校验成功后，覆盖安装到 191（`192.168.0.191:5555`）和 132 两台。两台设备均有核心破解，按本机签名配置直接安装，不预先重签。使用对应本轮最新 APK，通过 `adb -s <serial> install -r --no-streaming <apk>` 覆盖并保留数据，随后核对安装结果、版本与机上 APK SHA-256；设备离线或安装失败须明确报告，不得当作成功，不自动卸载、清数据、清日志或重启宿主。仅测试不打包时不安装。此规则取代此前 Debug 安装到 191 的约定。
- 构建：`libxposed api:102.0.0` 为 compileOnly，`service:102.0.0` 为 implementation；手写 `META-INF/xposed` 三个文件，不用 KSP、不引第三方 hook SDK。
- 规则：只读 `assets/anchors/<hostId>.json`，按 `minVersionCode` / `maxVersionCode` 过滤；改规则要升 `rulesVersion`（描述符缓存按它失效），规则随 APK 发版。每条规则必须写 `name`（目标中文名），界面明细和诊断文本直接取用，`AnchorRuleNameTest` 守住。
- 锚点：运行时解析只有 DexKit 一个引擎（`DexKitAnchorResolver`），同轮批量查询字符串、先类后方法，纯缓存不打开引擎；LSPosed 官方 DexSQL CLI 仅在 PC 侧跑版本矩阵。
- 缓存：普通模块版本、代码及 UI 更新不清适配缓存；查询语义或描述符格式变化时递增 `DexCacheScope.RESOLVER_VERSION`，规则变化仍升级 `rulesVersion`。
- 开发阶段：模块配置、账本和内部数据结构直接按当前格式实现，不新增旧模块版本迁移、双格式读取或兼容分支。宿主版本支持按实际锚点及验证结果维护。
- 存储：宿主 SharedPreferences 只保留 `x_module_config` 用于启动配置与导入导出；AI/通用接口配置、用量账本和朋友圈状态统一存 `x_data.db`，不新增独立 XML。
- 工作目录：后续开发统一在 `C:\Develop\Github\X` 的独立仓库和 `task/dexkit-opt` 分支进行；旧 `New` / `New-dexkit-opt` / `New-dexkit-ui-ai-353` 工作区停止维护，不再同步或发布。
- 适配层：功能代码只通过 `context.target` / `targetClass` / `targetList` / `targetConstructor` 取宿主成员，只认语义目标 id；混淆名（`cq3.r` 这类整段短名、`com.tencent.mm.storage.f9` 这类包名明文但类名混淆）只写在 `assets/anchors/<hostId>.json` 或 `adapt/<host>/*Targets.kt` 的定位器参数里，跨版本稳定的明文类名可留在功能层。`AnchorComplianceTest` 要求功能层混淆名为零，无锚点可表达、只能按名字定位的符号放 `adapt/<host>/<Host>Symbols.kt`。
- 类目标：规则写 `"kind": "class"` 注册成 `TargetKind.CLASS`，功能层用 `context.targetClass(id)` 取 `Class<*>`；类规则必须带 `classStrings` / `strings` / `invokes` / `methodName` 才会走锚点解析。规则里不允许出现 `staticName` 与版本登记字段，也不允许代码里做写死类名或方法名的兜底定位。
- 通用 API：用户提供的接口链接仅用于说明需求，不转为内置服务名称、地址预设、音色目录或专属行为。接口从空白配置或用户模板创建，请求字段、类型、位置、取值与响应映射由配置决定；首期文字转语音放在“智能”页，包含 MP3→SILK 和微信原生语音发送，图文后续再做。
