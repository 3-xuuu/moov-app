package com.moovpark.moovapp.testsupport;

import com.moovpark.moovapp.notification.EmailSender;
import com.moovpark.moovapp.notification.OutgoingEmail;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/** Thay {@code LogEmailSender} trong test: ghi lại email đã gửi, và giả lập lỗi gửi khi cần. */
@Component
public class RecordingEmailSender implements EmailSender {

    private final List<OutgoingEmail> sent = new CopyOnWriteArrayList<>();
    private final AtomicReference<Exception> failure = new AtomicReference<>();

    @Override
    public void send(OutgoingEmail email) throws Exception {
        Exception error = failure.get();
        if (error != null) {
            throw error;
        }
        sent.add(email);
    }

    public List<OutgoingEmail> sent() {
        return sent;
    }

    public void failWith(Exception error) {
        failure.set(error);
    }

    public void reset() {
        sent.clear();
        failure.set(null);
    }
}
