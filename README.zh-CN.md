# DSH for Android

[English](README.md) | 简体中文

[![Build](https://github.com/bekov001/dsh-android/actions/workflows/build.yml/badge.svg)](https://github.com/bekov001/dsh-android/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/bekov001/dsh-android?label=release)](https://github.com/bekov001/dsh-android/releases/latest)
[![APK Size](https://img.shields.io/badge/APK-2.8%20MB-2dd4bf)](https://github.com/bekov001/dsh-android/releases/latest)
[![Kotlin + Compose](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF)](https://developer.android.com/compose)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

面向 [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness) (DSH) 的**纯原生 Android 客户端**。连接到电脑上运行的 DSH 后，可以把你常用的会话固定成独立命名的聊天窗口——就像一个装满你专属 AI Agent 的即时通讯 App。

*非官方社区开源项目，与 DeepSeek 官方无隶属或背书关系。*

<p align="center"><img src="docs/hero.png" alt="DSH for Android 界面预览"></p>

> **10 秒体验：** 直接下载 [最新 APK（仅 2.8 MB）](https://github.com/bekov001/dsh-android/releases/latest)，在首屏点击 **"Try the demo"**，无需配置 DSH 即可完整体验界面与交互。

## 为什么做原生客户端？

| | **DSH for Android** | 移动端 Web UI / 套壳 WebView | 手机本地 Linux / proot |
|---|---|---|---|
| **架构** | 纯 Kotlin + Jetpack Compose（无 WebView） | 浏览器 / WebView 封装 | 内置 Ubuntu + Node + WebView |
| **安装包体积** | **2.8 MB** | 10–40 MB（或 7+ MB 前端资源） | 500 MB – 1 GB+ |
| **交互形态** | IM 聊天列表：只置顶你关心的 Agent 会话 | 把桌面端多栏 IDE 塞进手机屏 | 手机端独立运行环境 |
| **输入法与滚动** | 原生 Compose 输入法适配与流畅滚动 | 容易出现输入法遮挡、视口错位 | 与 WebView 一致 |
| **隐私与中转** | 直连你配对的主机，零遥测、零第三方服务 | 视具体封装而定 | 本地运行 |

## 核心功能

- **自定义 Agent 聊天列表：** 点击 `+`，选择文件夹和会话，自定义名称与配色。首页只显示你置顶的会话（例如 *Executive Assistant*、*Researcher*、*Finance*），告别冗长的会话树。
- **纯原生聊天体验：** Kotlin + Jetpack Compose，零 WebView。支持 Markdown、代码块、折叠思考过程（reasoning）、紧凑型工具调用行、历史消息分页加载。
- **实时流式输出：** 模型回复实时流式渲染，输入框内置一键停止当前轮次。
- **一次配对，加密存储：** 粘贴或扫码 DSH 远程访问配对链接即可连接，设备凭据通过 Android Keystore 硬件加密存储。
- **内置 Demo 模式：** 首屏直接进入演示模式，零门槛体验全部页面。

## 安装

前往 [Releases](https://github.com/bekov001/dsh-android/releases/latest) 下载 APK 安装，或通过 USB 执行：

```bash
adb install -r DSH-0.4.0.apk
```

支持 Android 10 及以上系统。当前预览版使用 debug 密钥签名。

## 连接方式

1. 在电脑端打开 DSH，进入 **Remote access**（设置旁的手机图标，当前依赖 `@linxin666/dsh-remote-web-ui` 插件）。
2. 复制配对链接（10 分钟内有效）。
3. 将链接粘贴进 App 点击 **Connect**，或直接扫码并通过 DSH 打开。

App 会通过链接对应的局域网或隧道地址直连你的电脑。

## 协议与架构

客户端直接复用了 DSH 远程 Web 端底层协议：

- **配对：** `POST <base>/api/pair/accept`（换取 `device id`）
- **RPC 调用：** `POST <base>/remote/api/<endpoint>`（`client-request` 信封）
- **流式复用：** 单条 WebSocket `<base>/remote/api/remote.mux` 承载多条逻辑流
- **鉴权：** 请求头携带 `x-dsh-remote-device: <device id>`

当前接入接口：`session/list`、`session/follow`、`session/page`、`session/prompt`、`session/cancel`。

客户端刻意暂不订阅 `$events` 流，避免在审批卡片完成前阻塞其他客户端的工具审批请求。

## 后续计划

- [ ] 工具审批卡片与提问卡片
- [ ] 图片与文件附件（开发中）
- [ ] 适配官方 `@deepseek-ai/dsh-client-remote-connection`（原生 `dsh web`）及新版 `@linxin666/dsh-remote-bridge` 协议
- [ ] 任务完成推送通知
- [ ] 语音输入
- [ ] 远程新建、重命名与归档会话

欢迎提 Issue、反馈问题或提交 PR！

## 隐私与开源协议

本应用仅与你配对的 DSH 主机通信，无任何埋点、分析或第三方服务器，且已禁用云端备份。基于 [MIT License](LICENSE) 开源。
