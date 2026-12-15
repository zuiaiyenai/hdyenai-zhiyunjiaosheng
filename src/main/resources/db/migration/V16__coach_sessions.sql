CREATE TABLE coach_session (
 id CHAR(36) PRIMARY KEY,
 user_id INT NOT NULL,
 scenario_code VARCHAR(32) NOT NULL,
 scenario_name VARCHAR(80) NOT NULL,
 status VARCHAR(16) NOT NULL,
 current_turn INT NOT NULL DEFAULT 0,
 active_attempt CHAR(36) NULL,
 lease_until DATETIME(6) NULL,
 started_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 finished_at DATETIME(6) NULL,
 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
 UNIQUE KEY uk_coach_owner (id,user_id),
 INDEX ix_coach_sessions (user_id,started_at,id),
 FOREIGN KEY (user_id) REFERENCES `user`(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE coach_message (
 id CHAR(36) PRIMARY KEY,
 session_id CHAR(36) NOT NULL,
 user_id INT NOT NULL,
 client_message_id CHAR(36) NOT NULL,
 turn_no INT NOT NULL,
 role VARCHAR(16) NOT NULL,
 content TEXT NOT NULL,
 status VARCHAR(16) NOT NULL,
 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
 UNIQUE KEY uk_coach_message_key (session_id,client_message_id,role),
 UNIQUE KEY uk_coach_turn_role (session_id,turn_no,role),
 FOREIGN KEY (session_id,user_id) REFERENCES coach_session(id,user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE coach_report (
 id CHAR(36) PRIMARY KEY,
 session_id CHAR(36) NOT NULL UNIQUE,
 user_id INT NOT NULL,
 status VARCHAR(16) NOT NULL,
 report_json JSON NULL,
 error_message VARCHAR(255) NULL,
 retry_count INT NOT NULL DEFAULT 0,
 claim_id CHAR(36) NULL,
 lease_until DATETIME(6) NULL,
 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
 FOREIGN KEY (session_id,user_id) REFERENCES coach_session(id,user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE coach_outbox (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 event_id CHAR(36) NOT NULL UNIQUE,
 aggregate_id CHAR(36) NOT NULL,
 event_type VARCHAR(60) NOT NULL,
 payload JSON NOT NULL,
 status VARCHAR(16) NOT NULL,
 retry_count INT NOT NULL DEFAULT 0,
 next_retry_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 claim_id CHAR(36) NULL,
 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 published_at DATETIME(6) NULL,
 INDEX ix_coach_delivery (status,next_retry_at,id),
 INDEX ix_coach_aggregate (aggregate_id,event_type),
 FOREIGN KEY (aggregate_id) REFERENCES coach_session(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
