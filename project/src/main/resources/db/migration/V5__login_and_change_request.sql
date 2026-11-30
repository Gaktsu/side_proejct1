-- ADR 0002: 수정 이력에 "누가"를 남기고, 팀원의 확정 요청을 최종 담당자가 승인하는 요청 테이블
ALTER TABLE `quality_case_revision`
    ADD COLUMN `changed_by` VARCHAR(50) NULL AFTER `result_summary`;

-- 지금은 해결(RESOLVE) 요청만. payload = 요청 본문(JSON), 승인하면 같은 트랜잭션에서 실제 변경
CREATE TABLE `change_request`
(
    `id`              BIGINT      NOT NULL AUTO_INCREMENT,
    `request_type`    VARCHAR(30) NOT NULL,
    `quality_case_id` BIGINT      NOT NULL,
    `payload`         JSON        NOT NULL,
    `status`          VARCHAR(30) NOT NULL,
    `requested_by`    VARCHAR(50) NOT NULL,
    `decided_by`      VARCHAR(50) NULL,
    `decided_at`      DATETIME(6) NULL,
    `reject_reason`   TEXT        NULL,
    `created_at`      DATETIME(6) NOT NULL,
    PRIMARY KEY (`id`),
    KEY `idx_change_request_status` (`status`),
    CONSTRAINT `fk_change_request_quality_case` FOREIGN KEY (`quality_case_id`) REFERENCES `quality_case` (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;
