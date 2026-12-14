# Qz-UILib Core

独立于 Minecraft 和图形平台的 UI 核心，提供场景、布局、控件、响应式状态与绘制命令。

**安装游戏模组**请下载 [Minecraft 完整安装包](https://github.com/QuanhuZeYu/Qz-UILib#安装)，无需单独下载 Core。

## 开发接入

```kotlin
repositories { mavenCentral() }
dependencies {
    implementation("asia.quanhuzeyu.uilib:core:5.0.0-beta5")
}
```

默认产物需要 Java 21；Java 8 项目改用 `asia.quanhuzeyu.uilib:core:5.0.0-beta5:java8`。字体、GL、媒体与桌面实现见 [Platform](https://github.com/QuanhuZeYu/Qz-UILib-Platform)。

## 从源码构建

`./gradlew build` 编译同一份 [核心源码](src/core)，分别用 Java 8 和 Java 21 运行广场检查。`./gradlew versionInfo` 显示本仓 Git 版本；`./gradlew publishWorkspace -PuilibRepository=<本地 Maven URI>` 供下游联调。正式发布前用 `verifyReleaseVersion` 核对工作区和精确的数字 annotated 标签。

只复查字体和内容资源时，运行 `./gradlew galleryVerify galleryVerifyJava21 -PgalleryChecks=content`。两种运行时都验证资源读取、布局选字和重载后的代际隔离。

- [规格目录](specs/README.md) · [场景与交互](src/core/java/club/heiqi/uilib/ui/scene) · [广场示例](src/gallery)
- [生产构建](build.gradle) · [验证应用](gradle/verification.gradle) · [Maven 与发布资产](gradle/publishing.gradle)

[发行记录](https://github.com/QuanhuZeYu/Qz-UILib-Core/releases) · [MIT](LICENSE) · [第三方许可](THIRD-PARTY-NOTICES.md)
