package com.jobpilot.ai;

/**
 * 工具面错误码的封闭集合（ARCHITECTURE.md §6）。
 * <p>
 * <b>与 {@code com.jobpilot.common.ErrorCode} 分开是有意的</b>：后者绑定 HTTP 状态映射，
 * 且 {@code GlobalExceptionHandler} 用不带 default 的 switch 穷尽映射——把「工具内部失败」
 * 塞进去会给那个 switch 塞进一堆永远走不到的分支。工具失败是给模型看的，不是给 HTTP 客户端看的。
 * <p>
 * 这些值会作为 {@code ToolExecutionResult.errorCode()} 出现在 trace 里，因此也承担
 * 「失败归因」的作用（PRD-FP-3.1）。
 */
public final class ToolErrorCode {

    /** 工具执行抛出异常（未归类） */
    public static final String TOOL_FAILED = "TOOL_FAILED";
    /** 工具执行超时 */
    public static final String TIMEOUT = "TIMEOUT";
    /** 参数非法：JSON 解析失败、缺必填字段、类型不对 */
    public static final String INVALID_ARGUMENTS = "INVALID_ARGUMENTS";
    /** 依赖不可用（如向量库离线且降级也失败） */
    public static final String UPSTREAM_UNAVAILABLE = "UPSTREAM_UNAVAILABLE";
    /** 模型请求了不存在的工具名 */
    public static final String UNKNOWN_TOOL = "UNKNOWN_TOOL";
    /**
     * 目标不存在，或不属于当前租户（两者对外不可区分）。
     * <p>
     * 与 {@link #INVALID_ARGUMENTS} 分开：参数合法但对象不在，与「参数本身有问题」是两种归因，
     * 混在一起会让 trace 里的失败原因误导排查。
     */
    public static final String NOT_FOUND = "NOT_FOUND";

    /**
     * 失败归因是否值得重试（纯分类，不触发自动重试）。
     * <p>瞬时性故障（超时 / 依赖不可用 / 未归类执行异常）归为可重试；
     * 参数非法、未知工具、目标不存在与未知错误码归为不可重试——重试同样不会成功。</p>
     */
    public static boolean isRetryable(String errorCode) {
        if (errorCode == null) {
            return false;
        }
        return switch (errorCode) {
            case TIMEOUT, UPSTREAM_UNAVAILABLE, TOOL_FAILED -> true;
            default -> false;
        };
    }

    private ToolErrorCode() {
    }
}
