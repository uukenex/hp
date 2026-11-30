package my.prac.core.baby.service;

import javax.annotation.Resource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 1분마다 수유 간격 알림과 사용자가 만든 알림 대상을 확인 */
@Component("core.baby.BabyNotifier")
public class BabyNotifier {

    private static final Logger logger = LoggerFactory.getLogger(BabyNotifier.class);

    @Resource(name = "core.baby.BabyService")
    private BabyService babyService;

    @Scheduled(cron = "0 * * * * *", zone = "Asia/Seoul")
    public void run() {
        try {
            int n = babyService.sendFeedReminders();
            if (n > 0) logger.info("수유 간격 알림 {}건 발송", n);
        } catch (Exception e) {
            logger.warn("수유 간격 알림 처리 실패", e);   // 다음 주기에 다시 시도
        }
        try {
            int n = babyService.sendCustomAlerts();
            if (n > 0) logger.info("사용자 알림 {}건 발송", n);
        } catch (Exception e) {
            logger.warn("사용자 알림 처리 실패", e);
        }
    }
}
