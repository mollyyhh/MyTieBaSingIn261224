<div align="center"> 
<h1 align="center">贴吧签到助手</h1>
<img src="https://img.shields.io/github/issues/srcrs/TiebaSignIn?color=green">
<img src="https://img.shields.io/github/stars/srcrs/TiebaSignIn?color=yellow">
<img src="https://img.shields.io/github/forks/srcrs/TiebaSignIn?color=orange">
<img src="https://img.shields.io/github/license/srcrs/TiebaSignIn?color=ff69b4">
<img src="https://img.shields.io/github/languages/code-size/srcrs/TiebaSignIn?color=blueviolet">
</div>

# 简介

用的是手机端的接口，签到经验更多，用户只需要填写`BDUSS`即可，每日自动帮你签到，最多支持`200`个贴吧签到。

# 功能

+ 贴吧签到（最多支持 200 个；失败自动重试，最多 5 轮）

+ 支持推送运行结果至微信（通过 Server酱）

+ 所有携带 `BDUSS` 的请求均走 HTTPS

# 使用方法

## 1.fork本项目

## 2.获取BDUSS

在网页中登录上贴吧，然后按下`F12`打开调试模式，在`cookie`中找到`BDUSS`，并复制其`Value`值。

![](./assets/获取BDUSS.gif)

## 3.将BDUSS添加到仓库的Secrets中

Name | Value
-|-
BDUSS | xxxxxxxxxxx

将上一步骤获取到的`BDUSS`粘贴到`Secrets`中

![](./assets/添加BDUSS.gif)

## 4.开启actions

默认`actions`是处于禁止的状态，需要手动开启。

![](./assets/开启actions.gif)

## 5.第一次运行actions

+ 在仓库的 `Actions` 页面选择 `Start`，点击 `Run workflow` 手动触发；也可以提交一次 `push`。

![](./assets/运行结果.gif)

## 成功了

每天北京时间 `05:17` 将会自动进行签到

## 添加 Server酱推送

在 [Server酱](https://sct.ftqq.com/) 获取 `SendKey`，然后在仓库的 `Secrets` 中添加名为 `SCKEY` 的变量（名称保持不变，值为 SendKey），格式如下

Name | Value
-|-
SCKEY | SCTxxxxxxxxxx

推送会根据 SendKey 形态自动选择官方入口：`SCT…`（Turbo）、`sctp…`（Server酱³）、`scx-…`（Server酱 Max），表单字段为 `title` 与 `desp`。未配置 `SCKEY` 时自动跳过推送。推送失败不会丢失签到结果，但会让本次运行以非零状态码结束。

## 本地构建与测试

项目使用 Maven 构建，要求 JDK 9+（推荐 JDK 17）编译，产物兼容 Java 8：

```bash
mvn test
mvn package
```

本地运行可以使用环境变量 `BDUSS`、`SCKEY`（也兼容将它们作为第一、第二个命令行参数传入）。

## 2020-11-01

+ 代码重构

+ 修改签到策略

大大提高一次运行，贴吧签到的成功率，基本很少的贴吧会签到失败。

+ 去除多用户的支持

+ 增加支持server酱推送，可以推送至微信

## 2020-10-19

~~增加支持多账户签到，每个账号的`BDUSS`使用`&&`分割，具体格式如下。~~
