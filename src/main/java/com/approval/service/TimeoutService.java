package com.approval.service;

import com.approval.entity.WfTask;
import com.approval.enums.TaskStatus;
import com.approval.mapper.WfTaskMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class TimeoutService {

    private final WfTaskMapper taskMapper;
    private final RedisTemplate<String, Object> redisTemplate;

    private static final String TIMEOUT_NOTIFY_KEY = "approval:timeout:notified:";

    @Scheduled(fixedDelayString = "${approval.timeout.check-interval-seconds:60}000")
    public void checkTimeoutTasks() {
        List<WfTask> overdueTasks = taskMapper.selectList(
                new LambdaQueryWrapper<WfTask>()
                        .eq(WfTask::getStatus, TaskStatus.PENDING.name())
                        .isNotNull(WfTask::getDeadline)
                        .le(WfTask::getDeadline, LocalDateTime.now()));

        for (WfTask task : overdueTasks) {
            String notifyKey = TIMEOUT_NOTIFY_KEY + task.getId();
            Boolean alreadyNotified = redisTemplate.hasKey(notifyKey);
            if (Boolean.TRUE.equals(alreadyNotified)) {
                continue;
            }

            log.warn("任务超时提醒: taskId={}, instanceId={}, assigneeId={}, nodeKey={}, deadline={}",
                    task.getId(), task.getInstanceId(), task.getAssigneeId(),
                    task.getNodeKey(), task.getDeadline());

            // 标记已提醒，24小时内不重复提醒
            redisTemplate.opsForValue().set(notifyKey, "1", 24, TimeUnit.HOURS);
        }
    }

    public List<WfTask> getOverdueTasks() {
        return taskMapper.selectList(
                new LambdaQueryWrapper<WfTask>()
                        .eq(WfTask::getStatus, TaskStatus.PENDING.name())
                        .isNotNull(WfTask::getDeadline)
                        .le(WfTask::getDeadline, LocalDateTime.now()));
    }
}
