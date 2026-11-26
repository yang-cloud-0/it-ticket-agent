package com.example.ticket.ticket;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface TicketMapper extends BaseMapper<Ticket> {

    /**
     * 带旧状态条件的更新（CAS）：两个请求同时把 IN_PROGRESS 改成 RESOLVED 时，
     * 只有一个能更新到 1 行，另一个更新 0 行，由 Service 报"已被修改"。
     * 同时 version + 1，让持有旧版本号的乐观锁更新也能感知到这次修改。
     */
    @Update("""
            UPDATE ticket SET status = #{to}, version = version + 1,
              resolved_at = CASE WHEN #{to} = 'RESOLVED' THEN NOW() WHEN #{to} = 'REOPENED' THEN NULL ELSE resolved_at END
            WHERE id = #{id} AND status = #{from}
            """)
    int casStatus(@Param("id") Long id, @Param("from") TicketStatus from, @Param("to") TicketStatus to);

    /** SLA 升级：以消息里的截止时间做条件，重复消息只会生效一次；P1 不再重新计时时 deadline 置空。 */
    @Update("""
            UPDATE ticket SET priority = #{priority}, sla_deadline = #{nextDeadline}, escalate_count = escalate_count + 1
            WHERE id = #{id} AND sla_deadline = #{deadline}
              AND status NOT IN ('RESOLVED', 'CLOSED', 'CANCELLED')
            """)
    int escalate(@Param("id") Long id, @Param("deadline") LocalDateTime deadline,
                 @Param("priority") String priority, @Param("nextDeadline") LocalDateTime nextDeadline);

    /**
     * 写回分类结果：只在 ai_status = PENDING 时生效（重复消息只写一次）；
     * 员工手选的分类不覆盖；不动 version，避免和抢单的乐观锁互相干扰。
     */
    @Update("""
            UPDATE ticket SET ai_status = 'DONE', ai_source = #{r.source}, ai_category = #{r.category},
              ai_priority = #{r.priority}, ai_assignee_id = #{r.assigneeId}, ai_confidence = #{r.confidence},
              ai_reason = #{r.reason}, category = IFNULL(category, #{r.category})
            WHERE id = #{id} AND ai_status = 'PENDING'
            """)
    int saveAiResult(@Param("id") Long id, @Param("r") com.example.ticket.ai.ClassificationResult r);

    @Select("""
            SELECT assignee_id AS assigneeId, COUNT(*) AS cnt FROM ticket
            WHERE assignee_id IS NOT NULL AND status IN ('ASSIGNED', 'IN_PROGRESS', 'REOPENED')
            GROUP BY assignee_id
            """)
    List<Map<String, Object>> openCountByAssignee();

    /** 统计口径：按 resolved_at（解决时间）落在区间内计数，而不是按创建时间；重开过的工单以最后一次解决为准。 */
    @Select("""
            SELECT COUNT(*) AS resolved,
                   ROUND(AVG(TIMESTAMPDIFF(MINUTE, created_at, resolved_at)), 1) AS avgMinutes
            FROM ticket
            WHERE resolved_at >= #{from} AND resolved_at < #{to} AND status IN ('RESOLVED', 'CLOSED')
            """)
    Map<String, Object> resolvedStats(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Select("""
            SELECT IFNULL(category, 'UNCLASSIFIED') AS category, COUNT(*) AS cnt
            FROM ticket WHERE created_at >= #{from} AND created_at < #{to}
            GROUP BY IFNULL(category, 'UNCLASSIFIED')
            """)
    List<Map<String, Object>> countByCategory(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
}
