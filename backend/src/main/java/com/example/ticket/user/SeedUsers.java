package com.example.ticket.user;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 演示账号：表为空时写入。密码在启动时用 BCrypt 加密，库里只存哈希。
 * 所有演示账号的密码都是 123456，仅用于本地体验。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SeedUsers implements ApplicationRunner {
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;

    private record Seed(String username, String realName, Role role, String group) {
    }

    private static final List<Seed> SEEDS = List.of(
            new Seed("admin", "管理员", Role.ADMIN, null),
            new Seed("agent_net", "网络坐席-赵工", Role.AGENT, "NETWORK"),
            new Seed("agent_acc", "账号坐席-钱工", Role.AGENT, "ACCOUNT"),
            new Seed("agent_hw", "硬件坐席-孙工", Role.AGENT, "HARDWARE"),
            new Seed("agent_sw", "软件坐席-李工", Role.AGENT, "SOFTWARE"),
            new Seed("emp1", "员工-周同学", Role.EMPLOYEE, null),
            new Seed("emp2", "员工-吴同学", Role.EMPLOYEE, null));

    @Override
    public void run(ApplicationArguments args) {
        if (userMapper.selectCount(null) > 0) {
            return;
        }
        String hash = passwordEncoder.encode("123456");
        for (Seed s : SEEDS) {
            User u = new User();
            u.setUsername(s.username());
            u.setRealName(s.realName());
            u.setRole(s.role());
            u.setSkillGroup(s.group());
            u.setPasswordHash(hash);
            userMapper.insert(u);
        }
        log.info("已写入 {} 个演示账号（密码 123456）", SEEDS.size());
    }
}
