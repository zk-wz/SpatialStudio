# C 入门项目

这是无需下载第三方依赖的双源码 C11 项目，用于测试 VS Code 查看、搜索、修改代码及终端编译。
`src/main.c` 是程序入口，`src/hello.c` 实现问候语和加法，`include/hello.h` 声明接口。
素材为仓库内自建测试代码，不含第三方源码。

在 VS Code 中选择“文件 → 打开文件夹”，输入：

```text
/home/spatialdesktop/SpatialStudioTestCases/development/c-hello
```

打开 `src/main.c`、`src/hello.c` 和 `include/hello.h`，检查中文注释及多文件切换。
搜索 `hello_message`，修改问候语后保存。C/C++ 智能跳转和调试需要另装相应扩展，本项目不依赖扩展。

选择“终端 → 新建终端”，执行：

```bash
cd /home/spatialdesktop/SpatialStudioTestCases/development/c-hello
gcc --version
make --version
make
./build/hello
```

初始输出：

```text
Hello, SpatialStudio!
19 + 23 = 42
```

也可直接使用 GCC，或让 Make 编译并运行：

```bash
mkdir -p build
gcc -std=c11 -Wall -Wextra -Wpedantic -Iinclude src/main.c src/hello.c -o build/hello
./build/hello
make run
make clean
```

修改问候语后再执行 `make run`，输出应对应已保存代码。编译结果仅在本项目的 `build/` 中；
`make clean` 只清除示例可执行文件和空的构建目录。
