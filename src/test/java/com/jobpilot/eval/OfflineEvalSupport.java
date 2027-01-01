package com.jobpilot.eval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 离线评测辅助：读取版本化 JSONL 数据集、汇总每类指标并写出报告。
 * <p>仅测试源使用，不依赖 Spring 上下文/数据库/真实模型。
 */
final class OfflineEvalSupport {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private OfflineEvalSupport() {
    }

    /** 单条用例结果：detail 只记期望/实际摘要，不落完整敏感输入。 */
    record CaseResult(String category, String name, boolean passed, String detail) {
    }

    /** 单类汇总指标。 */
    record CategoryScore(String category, int total, int passed, double accuracy) {
    }

    static List<JsonNode> readJsonl(String resourcePath) {
        InputStream in = OfflineEvalSupport.class.getClassLoader().getResourceAsStream(resourcePath);
        if (in == null) {
            throw new IllegalStateException("评测集资源不存在：" + resourcePath);
        }
        List<JsonNode> nodes = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            int lineNo = 0;
            while ((line = reader.readLine()) != null) {
                lineNo++;
                if (line.isBlank()) {
                    continue;
                }
                try {
                    JsonNode node = MAPPER.readTree(line);
                    if (node == null || !node.isObject()) {
                        throw new IllegalStateException("评测集第 " + lineNo + " 行不是 JSON 对象：" + resourcePath);
                    }
                    nodes.add(node);
                } catch (IOException e) {
                    throw new IllegalStateException("评测集第 " + lineNo + " 行解析失败：" + resourcePath, e);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("读取评测集失败：" + resourcePath, e);
        }
        if (nodes.isEmpty()) {
            throw new IllegalStateException("评测集为空：" + resourcePath);
        }
        return List.copyOf(nodes);
    }

    static CategoryScore score(String category, List<CaseResult> results) {
        int total = results.size();
        int passed = (int) results.stream().filter(CaseResult::passed).count();
        double accuracy = total == 0 ? 0.0 : (double) passed / total;
        return new CategoryScore(category, total, passed, accuracy);
    }

    /** 返回低于阈值的类别描述（{@code category=accuracy}），为空表示全部达标。 */
    static List<String> belowBaseline(List<CategoryScore> scores, double threshold) {
        return scores.stream()
                .filter(score -> score.accuracy() < threshold)
                .map(score -> score.category() + "=" + score.accuracy())
                .toList();
    }

    static double overallAccuracy(List<CategoryScore> scores) {
        int total = scores.stream().mapToInt(CategoryScore::total).sum();
        int passed = scores.stream().mapToInt(CategoryScore::passed).sum();
        return total == 0 ? 0.0 : (double) passed / total;
    }

    static void writeReport(Path reportPath, List<CategoryScore> scores, double overall,
                            List<String> failedNames) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("suite", "agent-offline-eval");
        root.put("overallAccuracy", overall);
        ArrayNode categories = root.putArray("categories");
        for (CategoryScore score : scores) {
            ObjectNode node = categories.addObject();
            node.put("category", score.category());
            node.put("total", score.total());
            node.put("passed", score.passed());
            node.put("accuracy", score.accuracy());
        }
        ArrayNode failed = root.putArray("failedCases");
        failedNames.forEach(failed::add);
        try {
            if (reportPath.getParent() != null) {
                Files.createDirectories(reportPath.getParent());
            }
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(reportPath.toFile(), root);
        } catch (IOException e) {
            throw new IllegalStateException("写出离线评测报告失败：" + reportPath, e);
        }
    }
}
