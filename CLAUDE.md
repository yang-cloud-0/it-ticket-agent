# 给 AI 编程助手的项目规则

- 事务只加在 Service 层，Controller 不开事务；事务内不调用外部 HTTP（包括大模型），用 AFTER_COMMIT 事件解耦
- 不要吞异常：业务错误抛 BizException，交给 GlobalExceptionHandler 统一返回
- 一次只改一个接口；改完说明怎么验证（curl 或测试用例）
- 新接口必须写清楚权限（@PreAuthorize）与参数校验（@Valid）
- 涉及并发的改动（幂等、抢单、缓存）必须附带并发测试
