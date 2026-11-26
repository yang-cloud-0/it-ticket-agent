package com.example.ticket.security;

import com.example.ticket.user.Role;

/** JWT 里携带的当前用户信息，放在 SecurityContext 的 principal 上。 */
public record LoginUser(Long id, String username, Role role, String skillGroup) {
    public boolean isEmployee() {
        return role == Role.EMPLOYEE;
    }
}
