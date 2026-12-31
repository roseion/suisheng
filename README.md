# 随声输入 · Suisheng

把闲置安卓手机变成 Ubuntu 的无线麦克风。在手机上点击或按住录音，由手机自动分段，由电脑转写、可选润色，再把结果送到电脑输入框。识别与润色在本机执行，不需要云端 API 密钥。

这个源码版包含 Android 客户端、浏览器页面和 Python 桌面服务。已有手机实测的是个人版，社区版已验证 Android 构建，尚未完成多机型测试。2.0 支持点击启停、连续听写、暂停续录和局域网遥控。详见 [使用说明](GUIDE.md)。浏览器页面保留 1.0 的 30 秒模式。

## 准备电脑

目标环境为 Ubuntu 24.04 x86_64、GNOME **Xorg**、Python 3.12 和同一可信局域网内的 Android 8.0 及以上手机。Wayland 不支持当前的模拟粘贴方式。建议在路由器中为电脑保留 DHCP 地址。

在项目根目录执行以下命令。安装脚本只在项目中创建虚拟环境和模型文件，模型约 1.36 GB，首次下载需要联网。下载后会核对 SHA-256。

```bash
sudo apt update
sudo apt install python3-venv python3-gi gir1.2-gtk-3.0 python3-cryptography curl qrencode iproute2 libglib2.0-bin xclip xdotool x11-utils ffmpeg
bash setup.sh
.venv/bin/python desktop/server.py
```

保持服务运行，在第二个终端从同一项目目录打开配对窗口。

```bash
.venv/bin/python desktop/manage.py
```

服务取默认路由对应的私有 IPv4 地址，在 TCP 8766 提供 HTTPS。若防火墙拦截，只对可信手机放行此端口。不要将该服务映射到公网。

## 连接手机

**浏览器试用**：扫描配对窗口二维码。服务自签证书，需核对地址和证书指纹。部分浏览器会拒绝麦克风，可使用录音文件入口，或构建下方 Android 客户端。

**Android 应用**：首次启动服务生成证书后，安装 JDK 17、zip、OpenSSL、[Android SDK](https://developer.android.com/tools) 的 Platform 34 和 Build Tools 34.0.0。让 ANDROID_HOME 指向 SDK 根目录。

```bash
sudo apt install openjdk-17-jdk zip openssl
export ANDROID_HOME="$HOME/Android/Sdk"
bash build.sh
```

把 build/Suisheng.apk 通过 USB 传到自己的手机安装。每台电脑用自己的地址和公开证书构建，请勿直接分发个人 APK。配对码 10 分钟有效，关闭配对窗口后未用的码失效。新配对会替换旧设备，日常使用只需启动服务。

## 第一次听写

1. 在电脑上打开文本编辑器并点入空白文档。
2. 用手机输入六位配对码，允许录音，点击录音，再次点击结束。
3. 核对原文和数字，再点「发送」。也可只复制到电脑剪贴板。自动输入默认关闭。
4. 退出服务可在运行终端按 Ctrl+C。丢失手机时在配对窗口选择取消已配对手机。

## 权限、限制与备份

- 配对设备可以改写电脑剪贴板、向允许的前台窗口发出粘贴、撤销和回车。请勿在密码框或敏感页面使用。窗口判断依赖 X11，无法判断输入框类型。只配对自己控制的手机。
- 电脑使用默认音频识别模型，润色可能改变意思。录音在内存中处理，不主动保存录音历史。系统剪贴板管理器可能保留发送的文字。
- 桌面状态在 desktop/state/。不要上传或分享此目录。请私下备份 sign.p12 和 sign.pass，后续覆盖安装需要相同签名。
- 更换电脑地址后重启服务并重新构建 APK。证书有效期 360 天。到期后停服，将 desktop/state/cert.pem 和 key.pem 移到安全备份位置，重启生成新证书，重新构建安装。
- 目前面向个人局域网测试。不同路由器、浏览器和桌面环境可能需要额外配置。

## 许可证

项目代码以 [MIT](LICENSE) 发布。模型和第三方依赖单独获取，不随本仓库重新授权。请分别查阅 [SenseVoice ONNX 模型](https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17)、[Qwen2.5 1.5B GGUF](https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF)、[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 和 [llama-cpp-python](https://github.com/abetlen/llama-cpp-python) 的许可条款。

欢迎提交 issue 和 PR。请附上脱敏后的系统版本和复现步骤，不要上传配对码、密钥、私人录音或完整运行目录。
