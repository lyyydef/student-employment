# 观看本地网站自动化测试

在资源管理器中双击前端目录里的 **watch-website-tests.cmd**。脚本先构建当前代码并启动本地测试服务。Chrome 自动打开后，左下角显示正在进行的测试和操作。终端同时显示通过、失败和阻塞。测试结束后会打开可点截图的 HTML 报告。

测试使用本次新建的 MySQL 数据目录和合成账号，可以反复运行。结束时关闭独立的 MySQL 和 Java 服务。报告、截图和日志位于项目根目录的 tmp/visual-qa 下，每次运行使用一个新的时间戳目录。

## 自定义执行

从项目根目录打开 PowerShell。

| 用法 | 命令 |
| --- | --- |
| 单独检查第三至第五阶段的交付流程（浏览器与接口混合联调） | `.\employment-front\watch-website-tests.cmd --delivery` |
| 放慢到每步约 700 毫秒 | `.\employment-front\watch-website-tests.cmd --speed 700` |
| 直接运行并返回结果码 | `python .\employment-front\scripts\watch-qa\start.py` |
| 在后台运行相同用例 | `python .\employment-front\scripts\watch-qa\start.py --headless` |

依赖本机已有的 Python、Node、Java、Maven、MySQL 和 Playwright。脚本默认使用已安装的 Chrome。可用 CAMPUS_QA_CHROME 指定 Chrome 路径，用 CAMPUS_QA_PLAYWRIGHT 指定已有 Playwright 模块路径。启动失败时可查看终端给出的对应构建或后端日志。

## 测试结果

- 覆盖访客浏览和搜索、帮助、学生简历、PDF 与 AI 助手、企业发布、管理员审核、学生投递、企业查看简历、面试和 Offer、校招报名、站内通知、三端工作台菜单、AI 模式切换和手机 Tabbar。
- 工作台菜单用例验证导航和页面标题。主要业务流程用例通过实际表单与按钮验证接口返回的数据和页面状态。
- 真实短信、真实模型、真机和业务的各项边界条件另行验收。
- 回归用例会检查 Mock 下 PDF 填入显示模型不可用并保留附件，也会检查学生确认初面和再次刷新后，展开区仍显示该记录。
- 退出码 0 表示通过，1 表示至少有失败或依赖阻塞，2 表示运行器或环境启动错误。
