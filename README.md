# Zut多平台终端

面向中原工学院学生的非官方 Android App。首页汇总当日课程、社慧通饮水、趣智校园洗澡和易校园电费。

## 使用

- **课表**点击「从教务自动导入」，在学校网页中登录，再进入「教务服务 → 个人服务 → 我的课表」。学期视图可一次读取整张课程表，包括屏幕外的课程。预览中可用「设首周」修正日期，App 按每张课程卡片的周次、星期和校区节次换算。若网页提供单周视图，也可以切换到其他周再导入。仍可导入 ICS 或手动添加课程。

教务统一认证的 HTTPS 地址解析或连接失败时，App 会使用学校门户当前解析到的 IPv4 地址重试该认证域名。学校原始登录网址及系统 TLS 证书校验继续适用。重试仅影响本应用内的统一认证连接，离开教务导入后释放。
- **饮水**打开支付宝，可搜索「社慧通小助手」或扫描饮水机二维码。若服务提供公开的 `https://qr.alipay.com/…` 分享链接，可以在饮水页设置入口。
- **洗澡**可在「洗澡 → 登录趣智校园」用已注册账号的手机号和密码登录，并在 App 内刷新趣智钱包余额。登录会话使用 Android Keystore 加密保存在本机，密码只用于此次登录。消费明细和用水操作可打开趣智校园。
- **电费**在「电费 → 登录易校园」里用易校园手机号加短信验证码登录，登录后自动读取你在易校园中绑定的寝室并显示余额，多寝室可切换，首页磁贴显示上次结果。校园代码默认 10465（中原工学院），可在页面内修改。登录票据用 Android Keystore 加密保存在本机，短信验证码只用于当次登录、不落盘。也可以打开易校园手动核对，并把余额或剩余电量记到首页。饮水和洗澡也支持本地记录，详情页显示记录时间。

课表和记录保存在本机，学校账号和密码由学校网页接收。电费查询不接收易校园密码，只用手机号加短信验证码登录，登录票据由本机密钥加密保存。导入按具体日期或页面给出的周次计算，单周视图只导入选中的一周。需要连接校园网时，请在校园网环境下打开教务。

重新导入 ICS 会替换之前从 ICS 导入的课表。重新读取教务会保留其他周和手动添加的课。ICS 导入范围是导入日期前后各一年，支持带时间的普通事件、日或周重复及例外日期。

## 软件更新

首页右上角点「更新」，即可查看当前版本并检查 GitHub 的最新正式版本。App 启动时最多每六小时检查一次。检测到新版后点「下载并安装」，App 会在后台下载安装包、核对 GitHub 给出的 SHA-256，校验通过后直接调起系统安装器，不再跳浏览器。首次需要在系统弹窗里允许「安装未知应用」一次。联网检查使用公开的 Release 版本信息。

发布时递增 `versionCode`，令 `versionName` 与 GitHub Release 标签的版本一致，例如 `0.2.3` 对应 `v0.2.3`，上传文件名为 `ZutTerminal-v0.2.3.apk` 的 APK，并使用与已安装版本相同的密钥签名。 [GitHub Releases](https://github.com/pooli580/zut-terminal/releases/latest)

## 构建

使用 JDK 17 或以上、Android SDK 35 和 Build Tools 35.0.0。最低支持 Android 8.0。可以在 Android Studio 打开此目录，或在设置 `JAVA_HOME` 和 `ANDROID_HOME` 后运行以下命令。

Windows PowerShell

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Ubuntu

```bash
bash ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

## 参考

- 课表入口按中原工学院教务处的选课通知配置。 [教务处通知](https://jwc.zut.edu.cn/info/1064/5254.htm) · [学校门户](https://i.zut.edu.cn/new/index.html)
- 校园服务模块参考泥石、Linyu、Sleepy 和 E-Campus-Electricity 的功能设计，界面与代码为本项目独立实现。 [泥石](https://github.com/gulijushi-svg/nishi) · [Linyu](https://github.com/yehu-imei/linyu) · [Sleepy](https://github.com/lingion/sleepy) · [E-Campus-Electricity](https://github.com/FoskyTech/E-Campus-Electricity)
- 趣智校园账号和钱包查询使用 Linyu 项目记录的服务格式。 [Linyu](https://github.com/yehu-imei/linyu)
- 社慧通分享入口按支付宝公开分享链接形式配置。 [支付宝文档](https://github.com/AlipayDocs/open-docs)
