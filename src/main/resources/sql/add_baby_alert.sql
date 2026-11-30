-- 시루노트: 사용자가 직접 만드는 알림 (예: 수유 1시간 후, 잠든 지 1시간 후)
CREATE TABLE TBABY_ALERT (
    ALERT_ID       NUMBER             PRIMARY KEY,
    BABY_ID        NUMBER             NOT NULL,
    TRIGGER_TYPE   VARCHAR2(20)       NOT NULL,   -- FEED(수유 후) / SLEEP_START(잠든 후) / WAKE(깬 후) / DIAPER(기저귀 후)
    MINUTES        NUMBER             NOT NULL,
    LABEL          VARCHAR2(60 CHAR),
    ENABLED        VARCHAR2(1)        DEFAULT 'Y' NOT NULL,
    LAST_EVENT_ID  NUMBER,                        -- 이미 알린 기록(LOG_ID). 같은 기록에 두 번 알리지 않음
    CREATED_BY     VARCHAR2(50),
    CREATED_AT     DATE               DEFAULT SYSDATE,
    IS_HIDDEN      NUMBER(1)          DEFAULT 0 NOT NULL
);
CREATE INDEX IDX_TBABY_ALERT_BABY ON TBABY_ALERT (BABY_ID);
CREATE SEQUENCE TBABY_ALERT_SEQ START WITH 1 INCREMENT BY 1 NOCACHE;
