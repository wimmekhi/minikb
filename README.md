# 一行键盘（minikb）

向 Minuum 致敬的安卓单行输入法：字母压成一行，点个大概位置，靠解码器猜词。

## 下载
最新版：[releases/v0.2.2/onerow-0.2.2.apk](releases/v0.2.2/onerow-0.2.2.apk)
SHA-256：`ccd4324ae11af737386cf3a0ad7d4da6c1e222e4fc7ee9c6f00c944a7133e3e3`

## 用法
- 单行：随便点大概位置，第一候选直接显示在输入框里
- 右滑：空格（上屏第一候选）；左滑：删一个字母；左长滑：删整个词
- 长按字母条：放大精选字母（打生词、人名）
- 上滑：全键盘；全键盘下滑：回单行；单行下滑：收起
- 候选栏：左键切单行/全键，右边 ⌫（长按连删）、⏎
- 双击空格 = 句号；密码/邮箱/网址框自动逐字输入
- 选过的词会被记住（只存手机本地，无联网权限）

## 进度
- v0.1.0：M0 英文（单行模糊解码、全键盘、符号页、手势、本地学习）
- v0.2.0：修复候选不出现（输入框光标回调误判导致每个字母被单独上屏）；上下文二元模型猜词；点击偏差自校准；▾ 展开最多 12 个候选；自己打的新词会进词典
- v0.2.1：设置页加「诊断」（自检 + 键盘日志，可一键复制）
- v0.2.2：Chrome 地址栏等网址/邮箱框也有候选（之前被当成逐字框）；密码、数字框才逐字
- 下一步：中文拼音、中英混输

## 构建
`bash build.sh <versionCode> <versionName>`（需 JDK17 + android-34 + aapt2/d8/apksigner，无 gradle；签名文件不在仓库里）。
解码器回归测试：`test/Sim.java`。

## 许可
英文词频表来自 [hermitdave/FrequencyWords](https://github.com/hermitdave/FrequencyWords)（CC-BY-SA-4.0）；英文二元词频来自 Peter Norvig 的 count_2w（Google Web Trillion Word Corpus 摘取）。
