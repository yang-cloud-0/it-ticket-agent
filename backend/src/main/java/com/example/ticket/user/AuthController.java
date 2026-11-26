package com.example.ticket.user;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ticket.common.BizException;
import com.example.ticket.common.ErrorCode;
import com.example.ticket.common.Result;
import com.example.ticket.security.CurrentUser;
import com.example.ticket.security.JwtService;
import com.example.ticket.security.LoginUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AuthController {
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public record LoginRequest(@NotBlank(message = "不能为空") String username,
                               @NotBlank(message = "不能为空") String password) {
    }

    public record LoginResponse(String token, LoginUser user) {
    }

    @PostMapping("/auth/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest req) {
        User u = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getUsername, req.username()));
        // 用户不存在和密码错误返回同一个提示，避免被用来探测账号是否存在
        if (u == null || !passwordEncoder.matches(req.password(), u.getPasswordHash())) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "用户名或密码错误");
        }
        LoginUser user = new LoginUser(u.getId(), u.getUsername(), u.getRole(), u.getSkillGroup());
        return Result.ok(new LoginResponse(jwtService.issue(user), user));
    }

    @GetMapping("/auth/me")
    public Result<LoginUser> me() {
        return Result.ok(CurrentUser.get());
    }

    /** 管理员查看全部用户。 */
    @GetMapping("/users")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<List<User>> users() {
        return Result.ok(userMapper.selectList(null));
    }

    public record AgentView(Long id, String realName, String skillGroup) {
    }

    /** 坐席台转派下拉框用：只暴露姓名和技能组，不返回密码哈希等字段。 */
    @GetMapping("/users/agents")
    @PreAuthorize("hasAnyRole('AGENT','ADMIN')")
    public Result<List<AgentView>> agents() {
        return Result.ok(userMapper.selectList(new LambdaQueryWrapper<User>().eq(User::getRole, Role.AGENT))
                .stream().map(u -> new AgentView(u.getId(), u.getRealName(), u.getSkillGroup())).toList());
    }
}
