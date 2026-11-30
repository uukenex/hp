package my.prac.core.baby.dto;

import java.io.Serializable;

/** 사용자가 만든 알림 규칙: "[기준 사건] 후 N분이 지나면 알림" */
public class BabyAlertDto implements Serializable {
    private static final long serialVersionUID = 1L;

    private int    alertId;
    private int    babyId;
    private String triggerType;   // FEED / SLEEP_START / WAKE / DIAPER
    private int    minutes;
    private String label;         // 알림에 덧붙일 메모(선택)
    private String enabled;       // Y / N
    private Long   lastEventId;
    private String createdBy;

    public int getAlertId() { return alertId; }
    public void setAlertId(int alertId) { this.alertId = alertId; }

    public int getBabyId() { return babyId; }
    public void setBabyId(int babyId) { this.babyId = babyId; }

    public String getTriggerType() { return triggerType; }
    public void setTriggerType(String triggerType) { this.triggerType = triggerType; }

    public int getMinutes() { return minutes; }
    public void setMinutes(int minutes) { this.minutes = minutes; }

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }

    public String getEnabled() { return enabled; }
    public void setEnabled(String enabled) { this.enabled = enabled; }

    public Long getLastEventId() { return lastEventId; }
    public void setLastEventId(Long lastEventId) { this.lastEventId = lastEventId; }

    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
}
