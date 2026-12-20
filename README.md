# Qz-UILib Core

用 Java 声明页面、布局和交互，同一套界面可以交给桌面窗口或 Minecraft 绘制。Core 负责状态、排版、输入和绘制命令，不依赖游戏或图形后端。

- **装游戏模组**：下载 [Minecraft 完整包](https://github.com/QuanhuZeYu/Qz-UILib#安装)。包里已配好 Core。
- **做桌面应用**：从 [Platform 的桌面示例](https://github.com/QuanhuZeYu/Qz-UILib-Platform#运行桌面示例) 开始。
- **写页面或自定义控件**：看下面的依赖和示例。

## 引入 Core

下面的 Gradle Kotlin DSL 示例使用已发布的 `5.0.0-beta6`。默认制品用于 Java 21；Java 8 项目把坐标改为 `asia.quanhuzeyu.uilib:core:5.0.0-beta6:java8`。

```kotlin
repositories {
    mavenCentral()
}

dependencies {
    implementation("asia.quanhuzeyu.uilib:core:5.0.0-beta6")
}
```

使用[工作台主题和画布输入更新](.changelogs/5.0.0-beta7.md)时，下载 [Core 5.0.0-beta7 Maven ZIP](https://github.com/QuanhuZeYu/Qz-UILib-Core/releases/download/5.0.0-beta7/qz-uilib-core-5.0.0-beta7-maven.zip)，把解压目录加入 Maven 仓库，将示例版本改为 `5.0.0-beta7`。

## 从示例入手

| 想做什么 | 从哪里看 |
| --- | --- |
| 声明一个页面 | [ScenePage](src/core/java/club/heiqi/uilib/ui/scene/host/ScenePage.java) 和 [示例目录](src/gallery/java/club/heiqi/uilib/testing/gallery/TestGallery.java) |
| 组合布局、面板与按钮 | [SceneLayouts](src/core/java/club/heiqi/uilib/ui/scene/layout/SceneLayouts.java) 和 [SceneAppearance](src/core/java/club/heiqi/uilib/ui/scene/control/SceneAppearance.java) |
| 做可翻页的列表或卡片网格 | [集合与主从示例](src/gallery/java/club/heiqi/uilib/testing/gallery/CollectionComponentsPage.java) 和 [SceneVirtualList](src/core/java/club/heiqi/uilib/ui/scene/control/SceneVirtualList.java) |

示例对应当前分支。自动分列、等比容器和只读进度条属于 [5.0.0-beta6 的变化](.changelogs/5.0.0-beta6.md)，使用这些接口时需配套升级宿主。

## 从源码构建

在仓库根目录运行 `./gradlew build`，同一份 [核心源码](src/core) 分别面向 Java 8 和 Java 21 构建。`./gradlew versionInfo` 显示实际版本；需要供其他工程使用时，运行 `./gradlew publishWorkspace -PuilibRepository=<本地 Maven URI>`。

[规格目录](specs/README.md) · [构建](build.gradle) · [示例验证](gradle/verification.gradle) · [Maven 装配](gradle/publishing.gradle)

[发行记录](https://github.com/QuanhuZeYu/Qz-UILib-Core/releases) · [MIT](LICENSE) · [第三方许可](THIRD-PARTY-NOTICES.md)
