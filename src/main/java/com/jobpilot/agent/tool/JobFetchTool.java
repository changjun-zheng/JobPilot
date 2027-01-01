package com.jobpilot.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.jobpilot.agent.AgentTool;
import com.jobpilot.ai.ApprovalMode;
import com.jobpilot.ai.ToolErrorCode;
import com.jobpilot.ai.ToolExecutionContext;
import com.jobpilot.ai.ToolExecutionResult;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 岗位/招聘页面抓取（AUTO，只读网络）：抓取公开 http(s) 页面并抽取纯文本，供模型提炼 JD。
 * <p><b>SSRF 防护</b>：只允许 http/https；解析全部 IP，任一为回环/私网/链路本地/组播/未指定地址即拒绝；
 * 不跟随重定向（3xx 不自动跳转）；连接 5s、整体 8s 超时；响应体最多读取 200KB、返回文本最多 12000 字。</p>
 */
@Component
public class JobFetchTool implements AgentTool {

    private static final String INPUT_SCHEMA = """
            {
              "type": "object",
              "properties": {
                "url": {"type": "string", "description": "公开的招聘页面 http(s) 链接"}
              },
              "required": ["url"]
            }""";
    private static final int MAX_BODY_BYTES = 200_000;
    private static final int MAX_TEXT_CHARS = 12_000;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @Override
    public String name() {
        return "job_fetch";
    }

    @Override
    public String description() {
        return "抓取一个公开的招聘/JD 页面 URL 并返回去除脚本样式后的纯文本；仅支持 http/https 公网地址，"
                + "禁止访问内网与本地地址，不跟随重定向。用户贴招聘链接或要求抓取岗位页面时调用。";
    }

    @Override
    public java.util.List<String> keywords() {
        return java.util.List.of("抓取", "招聘链接", "岗位链接", "这个链接", "网页内容", "jd 链接", "url");
    }

    @Override
    public String inputSchema() {
        return INPUT_SCHEMA;
    }

    @Override
    public ApprovalMode approvalMode() {
        return ApprovalMode.AUTO;
    }

    @Override
    public ToolExecutionResult execute(ToolExecutionContext context, String argumentsJson) {
        if (context == null || context.callId() == null) {
            return ToolExecutionResult.failed("unknown", name(), "缺少执行上下文", ToolErrorCode.INVALID_ARGUMENTS);
        }
        String callId = context.callId();
        try {
            JsonNode args = AgentToolSupport.parse(argumentsJson);
            AgentToolSupport.warnForgedUserId(args, name(), context);
            String rawUrl = args.path("url").asText("").strip();
            if (rawUrl.isEmpty()) {
                return ToolExecutionResult.failed(callId, name(), "缺少必填参数 url。", ToolErrorCode.INVALID_ARGUMENTS);
            }
            URI uri;
            try {
                uri = new URI(rawUrl);
            } catch (Exception e) {
                return ToolExecutionResult.failed(callId, name(), "URL 格式不合法。", ToolErrorCode.INVALID_ARGUMENTS);
            }
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
            if (!scheme.equals("http") && !scheme.equals("https")) {
                return ToolExecutionResult.failed(callId, name(), "只支持 http/https 链接。", ToolErrorCode.INVALID_ARGUMENTS);
            }
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                return ToolExecutionResult.failed(callId, name(), "URL 缺少主机名。", ToolErrorCode.INVALID_ARGUMENTS);
            }
            try {
                for (InetAddress address : InetAddress.getAllByName(host)) {
                    if (isBlockedAddress(address)) {
                        return ToolExecutionResult.failed(callId, name(),
                                "禁止访问内网、本地或保留地址。", ToolErrorCode.INVALID_ARGUMENTS);
                    }
                }
            } catch (Exception e) {
                return ToolExecutionResult.failed(callId, name(),
                        "无法解析主机名：" + host, ToolErrorCode.UPSTREAM_UNAVAILABLE);
            }
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(8))
                    .header("User-Agent", "JobPilot-Reader/1.0")
                    .GET()
                    .build();
            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                return ToolExecutionResult.failed(callId, name(),
                        "目标页面发生重定向（HTTP " + status + "），出于安全考虑不自动跟随，请提供最终页面链接。",
                        ToolErrorCode.UPSTREAM_UNAVAILABLE);
            }
            if (status < 200 || status >= 300) {
                return ToolExecutionResult.failed(callId, name(),
                        "页面返回 HTTP " + status + "，无法抓取。", ToolErrorCode.UPSTREAM_UNAVAILABLE);
            }
            byte[] bytes;
            try (InputStream in = response.body()) {
                bytes = in.readNBytes(MAX_BODY_BYTES);
            }
            String contentType = response.headers().firstValue("content-type").orElse("");
            if (!contentType.isEmpty() && !contentType.toLowerCase().contains("text")
                    && !contentType.toLowerCase().contains("html") && !contentType.toLowerCase().contains("json")) {
                return ToolExecutionResult.failed(callId, name(),
                        "链接内容不是文本页面（" + contentType + "）。", ToolErrorCode.INVALID_ARGUMENTS);
            }
            String body = new String(bytes, StandardCharsets.UTF_8);
            String text = htmlToText(body);
            if (text.isBlank()) {
                return ToolExecutionResult.failed(callId, name(),
                        "页面没有可提取的正文文本。", ToolErrorCode.UPSTREAM_UNAVAILABLE);
            }
            boolean truncated = text.length() > MAX_TEXT_CHARS;
            if (truncated) {
                text = text.substring(0, MAX_TEXT_CHARS);
            }
            String modelText = "页面内容（" + uri + "）：\n" + text
                    + (truncated ? "\n（内容过长，已截断）" : "");
            return ToolExecutionResult.success(callId, name(), modelText,
                    new FetchResult(uri.toString(), text, truncated));
        } catch (IllegalArgumentException e) {
            return ToolExecutionResult.failed(callId, name(), e.getMessage(), ToolErrorCode.INVALID_ARGUMENTS);
        } catch (Exception e) {
            return ToolExecutionResult.failed(callId, name(),
                    "抓取失败：" + e.getClass().getSimpleName(), ToolErrorCode.UPSTREAM_UNAVAILABLE);
        }
    }

    public record FetchResult(String url, String text, boolean truncated) {
    }

    /** 拒绝回环、私网、链路本地、组播、通配地址与 IPv6 唯一本地地址 */
    static boolean isBlockedAddress(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] raw = address.getAddress();
        if (raw.length == 16) {
            int first = raw[0] & 0xff;
            int second = raw[1] & 0xff;
            if ((first & 0xfe) == 0xfc) { // fc00::/7 唯一本地
                return true;
            }
            // IPv4-mapped IPv6 ::ffff:a.b.c.d
            if (first == 0 && second == 0 && raw[10] == (byte) 0xff && raw[11] == (byte) 0xff) {
                try {
                    return isBlockedAddress(InetAddress.getByAddress(
                            new byte[]{raw[12], raw[13], raw[14], raw[15]}));
                } catch (Exception ignored) {
                    return true;
                }
            }
        }
        if (raw.length == 4) {
            int first = raw[0] & 0xff;
            int second = raw[1] & 0xff;
            // 100.64.0.0/10 CGNAT 共享地址
            if (first == 100 && second >= 64 && second <= 127) {
                return true;
            }
        }
        return false;
    }

    /** 去 script/style/noscript 与标签，折叠空白；不做实体解码以外的内容执行 */
    static String htmlToText(String html) {
        if (html == null) {
            return "";
        }
        String s = html.replaceAll("(?is)<(script|style|noscript)[^>]*>.*?</\\1>", " ");
        s = s.replaceAll("(?is)<br\\s*/?>", "\n").replaceAll("(?is)</(p|div|li|h[1-6]|tr)>", "\n");
        s = s.replaceAll("(?s)<[^>]+>", " ");
        s = s.replace("&nbsp;", " ").replace("&amp;", "&")
                .replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'");
        s = s.replaceAll("[ \\t\\x0B\\f\\r]+", " ");
        s = s.replaceAll("\\n\\s*\\n+", "\n");
        return s.strip();
    }
}
