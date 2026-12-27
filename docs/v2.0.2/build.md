# RaceClock 2.0.2 源码

使用 Java 25 与 Maven 3.9。完整解压后在包含 race-clock 和 minigame-common 的目录中执行

    mvn -f race-clock/pom.xml package

生成的服务端插件位于 race-clock/target/race-clock-2.0.2.jar。服务器安装只需 JAR，不必安装 minigame-common。
首次构建需要取得 POM 中的 Paper API、Citizens API 等依赖。

## 共同维护

此版 minigame-common 为竞速的玩家恢复记录增加了旁观状态字段。若一起开发，可以把两个工程解压到同一工作目录，保留本包的公共源码。修改公共代码后分别构建并测试两个插件。
共同维护的逻辑包括入口 NPC、传送方向、聊天按钮和玩家恢复。两款插件保留各自的数据目录、旧字段名、恢复文件格式和命令。
