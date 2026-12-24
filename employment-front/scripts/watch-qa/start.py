# Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only
"""Build from the working tree and run the visible browser suite on an isolated localhost stack."""
import argparse
import contextlib
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import time
import urllib.request
import webbrowser


HERE = Path(__file__).resolve().parent
FRONT = HERE.parents[1]
ROOT = FRONT.parent
BACKEND = ROOT / "university-student-employment-backend"


def free_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def executable(name):
    found = shutil.which(name)
    if not found:
        raise RuntimeError(f"找不到 {name}，请确认它已安装并位于 PATH 中。")
    return found


def wait_for(process, ready, label):
    end = time.monotonic() + 100
    while process.poll() is None and time.monotonic() < end:
        if ready():
            return
        time.sleep(.45)
    raise RuntimeError(f"{label}启动失败或超时，请查看本次输出目录中的日志。")


def stop_process(process):
    if process.poll() is None:
        process.terminate()
        try:
            process.wait(timeout=10)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--delivery", action="store_true", help="只演示录用、岗位推荐与就业审核联调")
    parser.add_argument("--headless", action="store_true", help="无界面运行，适用于验收或 CI")
    parser.add_argument("--speed", type=int, default=360, help="可见模式下每个 Playwright 操作的延迟（毫秒）")
    parser.add_argument("--web-dir", type=Path, help="使用已构建的前端目录")
    args = parser.parse_args()
    if not 0 <= args.speed <= 2000:
        parser.error("--speed 应在 0 到 2000 毫秒之间")
    node = executable("node")
    java = executable("java")
    mysql = Path(executable("mysql"))
    mysqld = Path(executable("mysqld"))
    suffix = time.strftime("%Y%m%d-%H%M%S") + "-" + secrets.token_hex(2)
    output = ROOT / "tmp" / "visual-qa" / suffix
    output.mkdir(parents=True)
    temp = output / "temp"
    temp.mkdir()
    env = dict(os.environ, TEMP=str(temp), TMP=str(temp), PYTHONIOENCODING="utf8")
    web = args.web_dir.resolve() if args.web_dir else output / "web"
    print(f"结果目录  {output}", flush=True)

    with contextlib.ExitStack() as stack:
        def logfile(name):
            return stack.enter_context((output / name).open("wb"))

        def run_build(command, cwd, log_name):
            target = logfile(log_name)
            result = subprocess.run(command, cwd=cwd, env=env, stdout=target, stderr=subprocess.STDOUT)
            if result.returncode:
                raise RuntimeError(f"构建失败，请查看 {output / log_name}。")

        if args.web_dir is None:
            print("正在构建前端…", flush=True)
            run_build(["cmd.exe", "/d", "/c", "npm.cmd", "run", "build", "--", "--outDir", str(web)],
                      FRONT, "frontend.log")
        if not (web / "index.html").is_file():
            raise RuntimeError(f"找不到前端构建的 index.html（{web}）。")
        print("正在打包后端并准备独立数据库…", flush=True)
        run_build(["cmd.exe", "/d", "/c", "mvn.cmd", "-o", "-B", "-DskipTests", "package"], BACKEND, "maven.log")
        jar, = sorted((BACKEND / "employment-server" / "target").glob("employment-server-*.jar"))
        init = ["--no-defaults", f"--basedir={mysqld.parent.parent}", f"--datadir={output / 'mysql-data'}"]
        run_build([str(mysqld), *init, "--initialize-insecure", f"--log-error={output / 'mysql-init.log'}"],
                  output, "mysql-init-console.log")
        # Once its server is stopped, only the scratch database is removed. Evidence stays per run.
        scratch_db = (output / "mysql-data").resolve()
        if scratch_db.parent != output.resolve():
            raise RuntimeError("测试数据库目录不在本次输出目录内。")
        stack.callback(shutil.rmtree, scratch_db, ignore_errors=True)
        dbport = free_port()
        db = subprocess.Popen([str(mysqld), *init, "--bind-address=127.0.0.1",
                              f"--port={dbport}", "--mysqlx=OFF", "--skip-log-bin",
                              "--innodb-buffer-pool-size=128M", f"--log-error={output / 'mysql.log'}"],
                              cwd=output, env=env, stdout=logfile("mysql-console.log"), stderr=subprocess.STDOUT)
        stack.callback(stop_process, db)
        password = secrets.token_hex(20)
        dbargs = ["--no-defaults", "--host=127.0.0.1", f"--port={dbport}", "--protocol=TCP", "-uroot", "--connect-timeout=2"]
        mysql_env = dict(env, MYSQL_PWD="")
        def sql(statement):
            return subprocess.run([str(mysql), *dbargs], input=statement.encode("utf8"),
                                  stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, env=mysql_env).returncode == 0
        wait_for(db, lambda: sql("SELECT 1"), "MySQL")
        if not sql(f"ALTER USER 'root'@'localhost' IDENTIFIED BY '{password}';"):
            raise RuntimeError("无法设置测试数据库的临时密码。")
        mysql_env["MYSQL_PWD"] = password
        if not sql("CREATE DATABASE campus_visible CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"):
            raise RuntimeError("无法创建测试数据库。")
        mysqladmin = str(mysql.with_name("mysqladmin.exe"))
        def shutdown_database():
            if db.poll() is None:
                try:
                    subprocess.run([mysqladmin, *dbargs, "shutdown"], env=mysql_env, timeout=12,
                                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                    db.wait(timeout=12)
                except (OSError, subprocess.TimeoutExpired):
                    pass
        stack.callback(shutdown_database)
        appport, webport = free_port(), free_port()
        while webport == appport:
            webport = free_port()
        app_url = f"http://127.0.0.1:{appport}"
        front_url = f"http://127.0.0.1:{webport}"
        app_env = dict(env, DB_PASSWORD=password, EMPLOYMENT_JWT_SECRET=secrets.token_hex(36))
        app = subprocess.Popen([java, "-jar", str(jar), "--spring.profiles.active=visual-qa",
             "--server.address=127.0.0.1", f"--server.port={appport}", "--spring.sql.init.mode=always",
             f"--spring.datasource.url=jdbc:mysql://127.0.0.1:{dbport}/campus_visible?allowPublicKeyRetrieval=true&useSSL=false&serverTimezone=Asia/Shanghai",
             "--spring.datasource.username=root", f"--employment.cors.allowed-origins={front_url}",
             f"--employment.file.upload-dir={output / 'uploads'}", "--employment.sms.provider=disabled",
             "--employment.rate-limit.max-per-minute=60",
             "--ai.gateway.glm.api-key=", "--ai.gateway.mimo.api-key=", "--ai.gateway.deepseek.api-key="],
             cwd=output, env=app_env, stdout=logfile("backend.log"), stderr=subprocess.STDOUT)
        stack.callback(stop_process, app)

        def ready():
            try:
                with urllib.request.urlopen(app_url + "/api/v1/auth/login/options", timeout=2) as result:
                    return result.status == 200
            except OSError:
                return False

        wait_for(app, ready, "校园直聘后端")
        command = [node, str(HERE / "run.cjs"), app_url, str(webport), str(web), str(output),
                   "0" if args.headless else str(args.speed), "headless" if args.headless else "headed"]
        if args.delivery:
            command.append("--delivery")
        result = subprocess.run(command, cwd=FRONT, env=env)
        report = output / "report.html"
        if report.exists():
            print(f"\n浏览器测试报告  {report}", flush=True)
            if not args.headless:
                webbrowser.open(report.as_uri())
        return result.returncode


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, RuntimeError, ValueError) as error:
        import sys
        print(f"测试启动失败：{error}", file=sys.stderr)
        raise SystemExit(2)
