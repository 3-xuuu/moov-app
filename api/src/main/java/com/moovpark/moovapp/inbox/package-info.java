/**
 * Hộp thư của nhân sự (plan Nhóm 17): endpoint đọc hộp thư (N1) và thông báo tự soạn (N3: trung tâm gửi học sinh, Moov gửi trung tâm),
 * sở hữu bảng {@code announcements}. Module này gọi {@code notification}, {@code staff}, {@code code}, {@code student}, {@code content}, {@code center},
 * {@code platform}, {@code shared}; KHÔNG module nào gọi nó: ghi hộp thư là việc của {@code staff.StaffNotices} và
 * {@code notification.InAppNotifications}.
 */
package com.moovpark.moovapp.inbox;
