"""JobPilot 前端 Playwright 冒烟测试。

用法（本地 Python 需安装 playwright）：
    python frontend/e2e/smoke.py
可选环境变量：
    JOBPILOT_FE_URL            默认 http://127.0.0.1:5173
    JOBPILOT_BROWSER_PATH      浏览器可执行文件路径；缺省用 Playwright 自带 chromium
    JOBPILOT_E2E_SHOTS         截图输出目录；默认系统临时目录/jobpilot-ui-shots
"""
import json
import os
import sys
import uuid
from pathlib import Path

from playwright.sync_api import sync_playwright

BASE = os.environ.get("JOBPILOT_FE_URL", "http://127.0.0.1:5173").rstrip("/")
BROWSER = os.environ.get("JOBPILOT_BROWSER_PATH") or None
DEFAULT_EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
if BROWSER is None and Path(DEFAULT_EDGE).exists():
    BROWSER = DEFAULT_EDGE
OUT = Path(os.environ.get("JOBPILOT_E2E_SHOTS", str(Path(os.environ.get("TEMP", ".")) / "jobpilot-ui-shots")))
OUT.mkdir(parents=True, exist_ok=True)

report = {"pages": [], "console_errors": [], "failed_requests": [], "page_errors": []}
email = f"ui-{uuid.uuid4().hex[:8]}@example.com"
password = "Test12345!"

with sync_playwright() as p:
    launch_kwargs = {"headless": True}
    if BROWSER:
        launch_kwargs["executable_path"] = BROWSER
    browser = p.chromium.launch(**launch_kwargs)
    page = browser.new_page(viewport={"width": 1440, "height": 900})
    page.on("console", lambda m: report["console_errors"].append(m.text) if m.type == "error" else None)
    page.on("pageerror", lambda e: report["page_errors"].append(str(e)))
    page.on("requestfailed", lambda r: report["failed_requests"].append(f"{r.method} {r.url} {r.failure}"))

    page.goto(BASE + "/login", wait_until="networkidle")
    page.wait_for_function(
        "() => { const img = document.querySelector('.auth-brand img'); return !!img && img.complete && img.naturalWidth > 0; }"
    )
    favicon_links = page.eval_on_selector_all(
        "link[rel='icon']",
        "els => els.map(e => ({ href: e.getAttribute('href'), sizes: e.getAttribute('sizes'), type: e.getAttribute('type') }))",
    )
    favicon_status = {}
    for link in favicon_links:
        resp = page.request.get(BASE + link["href"])
        favicon_status[link["href"]] = resp.status
    report["favicon_links"] = favicon_links
    report["favicon_status"] = favicon_status
    report["login_brand_loaded"] = page.locator(".auth-brand img").evaluate(
        "img => ({ src: img.getAttribute('src'), naturalWidth: img.naturalWidth })"
    )
    if not favicon_links or any(status != 200 for status in favicon_status.values()):
        raise AssertionError(f"favicon 配置或加载失败：{favicon_links} / {favicon_status}")
    page.screenshot(path=str(OUT / "01-login.png"))
    page.get_by_role("tab", name="注册").click()
    page.locator("input[placeholder='you@example.com']:visible").fill(email)
    page.locator("input[placeholder='至少 8 位']:visible").fill(password)
    page.locator("input[placeholder='再次输入密码']:visible").fill(password)
    page.locator(".consent .el-checkbox__input").click()
    page.get_by_role("button", name="注册并登录").click()
    page.wait_for_url("**/chat", timeout=15000)
    page.wait_for_timeout(1000)
    page.wait_for_function(
        "() => { const img = document.querySelector('.topbar .brand-mark'); return !!img && img.complete && img.naturalWidth > 0; }"
    )
    report["topbar_brand_loaded"] = page.locator(".topbar .brand-mark").evaluate(
        "img => ({ src: img.getAttribute('src'), naturalWidth: img.naturalWidth })"
    )
    report["registered"] = email

    # 顶栏胶囊导航：点文字链接能跳到对应页面，且当前项有选中态
    page.locator(".nav-pill").get_by_role("link", name="审批中心").click()
    page.wait_for_url("**/approvals", timeout=10000)
    active_nav = page.locator(".nav-pill .nav-item.active").inner_text().strip()
    report["nav_active_after_click"] = active_nav
    if active_nav != "审批中心":
        raise AssertionError(f"顶栏选中态不对：{active_nav}")

    for path, name in [
        ("/chat", "对话"), ("/jobs", "找岗位"), ("/match", "岗位匹配"),
        ("/approvals", "审批中心"), ("/applications", "投递看板"),
        ("/profile", "求职画像"), ("/interview", "面试模拟"), ("/knowledge", "知识库"),
        ("/memories", "长期记忆"), ("/account", "账号"),
    ]:
        page.goto(BASE + path, wait_until="networkidle")
        page.wait_for_timeout(600)
        body = page.locator("body").inner_text()
        ok = name in body
        report["pages"].append({"path": path, "expected": name, "ok": ok})
        page.screenshot(path=str(OUT / f"03-{path.strip('/')}.png"), full_page=True)
        if not ok:
            raise AssertionError(f"页面 {path} 未包含预期标题「{name}」")

    # 画像页实际填写并保存，验证前后端联调
    page.goto(BASE + "/profile", wait_until="networkidle")
    inputs = page.locator("input[type=text], textarea")
    if inputs.count() >= 4:
        inputs.nth(0).fill("2028 届 Java 后端")
        inputs.nth(1).fill("Java 后端开发")
        inputs.nth(2).fill("杭州、深圳")
        inputs.nth(3).fill("Java, Spring Boot, MySQL, Redis")
        page.get_by_role("button", name="保存").click()
        page.wait_for_timeout(1200)
        report["profile_save_toast"] = page.locator(".el-message").all_inner_texts()
        if not any("已保存" in t for t in report["profile_save_toast"]):
            raise AssertionError(f"画像保存未出现成功提示：{report['profile_save_toast']}")
        page.screenshot(path=str(OUT / "04-profile-saved.png"), full_page=True)

    page.goto(BASE + "/account", wait_until="networkidle")
    page.wait_for_timeout(600)
    acct = page.locator("body").inner_text()
    report["account_has_quota"] = "今日 token 配额" in acct
    report["account_has_export"] = "导出我的数据" in acct
    report["account_has_plan"] = "订阅套餐" in acct
    if not report["account_has_quota"] or not report["account_has_export"] or not report["account_has_plan"]:
        raise AssertionError("账号页缺少配额条、套餐或导出按钮")

    # 岗位匹配：刚保存的画像含 Java / Spring Boot / MySQL / Redis，JD 里的 Kafka 应为缺口
    page.goto(BASE + "/match", wait_until="networkidle")
    page.wait_for_timeout(600)
    page.locator("textarea").fill("岗位职责：要求 2 年以上经验，熟悉 Java、Spring Boot、MySQL、Kafka 与 Docker。")
    page.get_by_role("button", name="开始匹配").click()
    page.wait_for_selector(".result .score strong", timeout=10000)
    page.wait_for_timeout(300)
    report["match_score"] = page.locator(".result .score strong").inner_text().strip()
    hit_tates = page.locator(".result .tag.hit").all_inner_texts()
    miss_tags = page.locator(".result .tag.miss").all_inner_texts()
    report["match_hit_has_java"] = "Java" in hit_tates
    report["match_miss_has_kafka"] = "Kafka" in miss_tags
    if not report["match_hit_has_java"] or not report["match_miss_has_kafka"]:
        raise AssertionError(f"匹配结果不符合预期：hit={hit_tates} miss={miss_tags}")
    page.screenshot(path=str(OUT / "03-match-result.png"), full_page=True)

    # 找岗位：平台职位列表（带 JD）
    page.goto(BASE + "/jobs", wait_until="networkidle")
    page.wait_for_selector(".job-card", timeout=10000)
    page.wait_for_timeout(300)
    report["jobs_job_cards"] = page.locator(".job-card").count()
    report["jobs_count_text"] = page.locator(".result-count").inner_text().strip()
    if report["jobs_job_cards"] < 1:
        raise AssertionError("找岗位没有加载到任何在架职位")
    # 优先挑种子职位「Java 后端开发」验证 JD 与匹配预填（库里可能还有测试留下的短 JD 职位）
    card = page.locator(".job-card", has_text="Java 后端开发")
    if card.count() == 0:
        card = page.locator(".job-card")
    card = card.first
    # 查看 JD 弹窗（列表只给摘要，点开时取详情带原文）
    card.locator(".link-btn", has_text="查看 JD").click()
    page.wait_for_selector(".jd-dialog .jd-text", timeout=10000)
    report["jobs_jd_dialog_title"] = page.locator(".jd-dialog .el-dialog__title").inner_text().strip()
    report["jobs_jd_length"] = len(page.locator(".jd-dialog .jd-text").inner_text().strip())
    if report["jobs_jd_length"] < 10:
        raise AssertionError("查看 JD 弹窗没加载到 JD 原文")
    page.screenshot(path=str(OUT / "03-jobs-jd.png"))
    page.locator(".jd-dialog").get_by_role("button", name="关闭", exact=True).click()
    page.wait_for_timeout(400)
    # 匹配诊断：带 ?job=<id> 跳转，匹配页预填公司、岗位名与 JD
    card.locator(".link-btn", has_text="匹配诊断").click()
    page.wait_for_url("**/match?job=*", timeout=10000)
    page.wait_for_timeout(1200)
    report["match_prefilled_jd_length"] = len(page.locator("textarea").input_value())
    report["match_prefilled_source"] = page.locator(".strip", has_text="已从平台职位").count()
    if report["match_prefilled_jd_length"] < 10 or report["match_prefilled_source"] != 1:
        raise AssertionError(
            f"从找岗位跳转匹配页未预填 JD：{report['match_prefilled_jd_length']} / {report['match_prefilled_source']}"
        )
    page.screenshot(path=str(OUT / "03-jobs-match-prefilled.png"), full_page=True)

    # 投递看板：通过弹窗真实新增一条投递，验证表单与统计联动
    page.goto(BASE + "/applications", wait_until="networkidle")
    page.get_by_role("button", name="新增投递").click()
    dialog = page.locator(".el-dialog:visible")
    dialog.locator("input[placeholder='如：字节跳动']").fill("字节跳动")
    dialog.locator("input[placeholder='如：Java 后端开发']").fill("Java 后端开发")
    dialog.locator("textarea").fill("官网投递，等待笔试通知")
    dialog.get_by_role("button", name="保存").click()
    page.wait_for_timeout(900)
    apps_body = page.locator("body").inner_text()
    report["application_created"] = "字节跳动" in apps_body and "Java 后端开发" in apps_body
    if not report["application_created"]:
        raise AssertionError("新增投递后列表未出现记录")
    page.screenshot(path=str(OUT / "03-applications-filled.png"))

    # 移动端：核心页面不允许出现横向溢出
    page.set_viewport_size({"width": 390, "height": 844})
    mobile_overflow = {}
    for path in ["/chat", "/jobs", "/match", "/applications", "/profile", "/memories", "/account"]:
        page.goto(BASE + path, wait_until="networkidle")
        page.wait_for_timeout(500)
        overflow = page.evaluate("document.documentElement.scrollWidth - window.innerWidth")
        mobile_overflow[path] = overflow
        if path == "/chat":
            page.screenshot(path=str(OUT / "06-mobile-chat.png"), full_page=True)
    report["mobile_overflow"] = mobile_overflow
    if any(v > 2 for v in mobile_overflow.values()):
        raise AssertionError(f"移动端出现横向溢出：{mobile_overflow}")

    # 移动端：顶栏「菜单」打开抽屉，抽屉内可导航，且跳转后自动关闭
    page.goto(BASE + "/chat", wait_until="networkidle")
    # 「账号菜单」也含「菜单」二字，这里必须精确匹配
    page.get_by_role("button", name="菜单", exact=True).click()
    drawer = page.locator(".el-drawer:visible")
    drawer.get_by_role("link", name="投递看板").click()
    page.wait_for_url("**/applications", timeout=10000)
    page.wait_for_timeout(500)
    report["mobile_drawer_closed"] = page.locator(".el-drawer:visible").count() == 0
    if not report["mobile_drawer_closed"]:
        raise AssertionError("移动端抽屉导航后没有自动关闭")
    page.screenshot(path=str(OUT / "06-mobile-applications.png"), full_page=True)

    mobile_login = browser.new_page(viewport={"width": 390, "height": 844})
    mobile_login.goto(BASE + "/login", wait_until="networkidle")
    mobile_login.wait_for_function(
        "() => { const img = document.querySelector('.auth-brand img'); return !!img && img.complete && img.naturalWidth > 0; }"
    )
    report["mobile_login_brand_loaded"] = mobile_login.locator(".auth-brand img").evaluate(
        "img => ({ src: img.getAttribute('src'), naturalWidth: img.naturalWidth })"
    )
    mobile_login.screenshot(path=str(OUT / "01-login-mobile.png"))
    mobile_login.close()

    # 注销账号（放在最后一步，不可逆）：确认语 + 当前密码 → 回登录页，旧账号无法再登录
    page.set_viewport_size({"width": 1280, "height": 900})
    page.goto(BASE + "/account", wait_until="networkidle")
    page.wait_for_timeout(500)
    page.get_by_role("button", name="注销账号").click()
    del_dialog = page.locator(".el-dialog:visible")
    del_dialog.locator("input[placeholder='注销账号']").fill("注销账号")
    del_dialog.locator("input[type=password]").fill(password)
    page.screenshot(path=str(OUT / "03-account-delete-dialog.png"))
    del_dialog.get_by_role("button", name="确认注销").click()
    page.wait_for_url("**/login", timeout=10000)
    report["account_deleted"] = True
    report["account_deleted_redirect_login"] = "/login" in page.url
    # 旧账号不能再登录（这一步的 400 是预期内的，不计入冒烟失败的 console_errors）
    errors_before_relogin = len(report["console_errors"])
    page.get_by_role("tab", name="登录").click()
    page.locator("input[placeholder='you@example.com']:visible").fill(email)
    page.locator("input[placeholder='请输入密码']:visible").fill(password)
    page.get_by_role("button", name="登录", exact=True).click()
    page.wait_for_timeout(1500)
    report["deleted_account_login_blocked"] = "/login" in page.url
    report["console_errors_on_expected_failed_login"] = report["console_errors"][errors_before_relogin:]
    del report["console_errors"][errors_before_relogin:]
    if not report["deleted_account_login_blocked"]:
        raise AssertionError("注销后的账号仍然能登录")
    browser.close()

print(json.dumps(report, ensure_ascii=False, indent=2))
if report["console_errors"] or report["page_errors"] or report["failed_requests"]:
    print("存在前端运行期错误，冒烟失败", file=sys.stderr)
    sys.exit(1)
