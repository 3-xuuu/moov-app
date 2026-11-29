-- B23 (review): mục trong hàng chờ ghép trận im lặng quá ngần này thì bị loại.
-- Máy khách hỏi trạng thái hàng chờ mỗi giây khi đang chờ; đóng tab, sập trình duyệt hay mất mạng thì thôi hỏi. Không loại thì người vắng mặt vẫn bị ghép vào trận:
-- đối thủ chờ một người không có ở đó, và người vắng mặt bị tính thua (hai tài khoản quen nhau cũng cày điểm hạng được bằng cách bỏ tab).
INSERT INTO platform_settings (key, value) VALUES ('arena.queue_idle_seconds', '30');
