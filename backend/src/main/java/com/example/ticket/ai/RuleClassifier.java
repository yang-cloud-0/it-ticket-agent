package com.example.ticket.ai;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 关键词规则分类。它是兜底方案：大模型不可用、输出不合法或置信度太低时使用，
 * 所以必须足够简单、确定、零依赖。
 */
@Component
public class RuleClassifier {
    private static final Map<String, List<String>> RULES = new LinkedHashMap<>();

    static {
        RULES.put("NETWORK", List.of("vpn", "网络", "wifi", "无线", "断网", "网速", "上不了网", "内网", "dns"));
        RULES.put("ACCOUNT", List.of("密码", "账号", "登录", "锁定", "权限", "邮箱", "域账号", "ad", "2fa", "验证码"));
        RULES.put("HARDWARE", List.of("打印机", "显示器", "键盘", "鼠标", "电脑", "笔记本", "卡纸", "蓝屏", "开不了机", "投影"));
        RULES.put("SOFTWARE", List.of("outlook", "office", "excel", "word", "安装", "软件", "teams", "钉钉", "飞书", "报错", "激活"));
    }

    public record RuleResult(String category, String priority, int hits) {
    }

    public RuleResult classify(String title, String content) {
        String text = (title + " " + content).toLowerCase(Locale.ROOT);
        String best = "OTHER";
        int bestHits = 0;
        for (var e : RULES.entrySet()) {
            int hits = (int) e.getValue().stream().filter(text::contains).count();
            if (hits > bestHits) {
                best = e.getKey();
                bestHits = hits;
            }
        }
        String priority = text.contains("全部") || text.contains("所有人") || text.contains("紧急") ? "P1" : "P3";
        return new RuleResult(best, priority, bestHits);
    }
}
