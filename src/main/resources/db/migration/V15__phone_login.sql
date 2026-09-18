ALTER TABLE `user`
    ADD COLUMN phone VARCHAR(20) NULL AFTER username,
    ADD CONSTRAINT uk_user_phone UNIQUE (phone);
