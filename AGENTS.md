# Repository workflow

- 本项目的主分支是 `main`，远程仓库是 `origin`（`git@github.com:Teachen/-.git`）。
- 用户已授权：每次完成并验证代码修改后，将本次任务相关的变更提交并推送到 `origin/main`。
- 提交前运行与风险相称的测试、构建或 Lint；失败时不要推送。
- 只暂存本任务相关文件，保留用户尚未提交的其他修改。
- 提交前检查敏感信息，禁止提交 API Key、签名文件、`local.properties`、`keystore.properties`、环境变量文件或构建产物。
- 提交信息使用清晰的中文或 Conventional Commits 格式；推送失败时保留本地提交并向用户报告原因。
