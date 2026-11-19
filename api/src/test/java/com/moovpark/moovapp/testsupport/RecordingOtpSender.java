package com.moovpark.moovapp.testsupport;

import com.moovpark.moovapp.student.OtpSender;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/** Thay {@code LogOtpSender} trong test: ghi lại OTP đã "gửi" tới số điện thoại, và giả lập lỗi gửi khi cần. */
@Component
@ConditionalOnProperty(name = "moovapp.otp.sender", havingValue = "recording")
public class RecordingOtpSender implements OtpSender {

    public record Sent(String phone, String code, String locale) {
    }

    private final List<Sent> sent = new CopyOnWriteArrayList<>();
    private final AtomicReference<Exception> failure = new AtomicReference<>();
    private volatile boolean phoneEnabled = true;

    @Override
    public boolean phoneEnabled() {
        return phoneEnabled;
    }

    /** Giả lập {@code moovapp.otp.sender=off}. */
    public void disablePhone() {
        phoneEnabled = false;
    }

    @Override
    public void sendToPhone(String phone, String code, String locale) throws Exception {
        Exception error = failure.get();
        if (error != null) {
            throw error;
        }
        sent.add(new Sent(phone, code, locale));
    }

    public List<Sent> sent() {
        return sent;
    }

    /** OTP của lần gửi gần nhất tới số này. */
    public String lastCodeFor(String phone) {
        return sent.stream().filter(s -> s.phone().equals(phone)).reduce((a, b) -> b).orElseThrow().code();
    }

    public void failWith(Exception error) {
        failure.set(error);
    }

    public void reset() {
        sent.clear();
        failure.set(null);
        phoneEnabled = true;
    }
}
