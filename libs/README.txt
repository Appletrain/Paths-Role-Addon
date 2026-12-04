把两个前置 jar 放到这个目录（libs/），否则无法编译：

  star_rail_express-4.3.0.jar
  wathe-1.3.2-1.21.1.jar

说明：
1. 这两个 jar 不随源码提交，仓库里也不会包含（.gitignore 已排除 libs/*.jar）。
2. 放好后执行 gradlew.bat build（Linux/macOS 用 ./gradlew build）。
3. 产物在 build/libs/Paths-Role-1.1.0.jar。
