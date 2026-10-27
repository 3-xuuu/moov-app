package com.moovpark.moovapp.staff;

/** Vai trò của nhân sự trong một trung tâm (cột {@code center_members.role}). Thứ tự khai báo là thứ tự quyền: tăng dần. */
public enum CenterRole {
    TEACHER,
    OWNER;

    /** Quyền của vai trò này có đủ cho việc đòi hỏi vai trò {@code required} không. */
    public boolean atLeast(CenterRole required) {
        return compareTo(required) >= 0;
    }
}
