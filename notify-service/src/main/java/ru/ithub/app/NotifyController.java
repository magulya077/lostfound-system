package ru.ithub.app;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class NotifyController {
    private static final Logger LOG = LoggerFactory.getLogger(NotifyController.class);
    private final ArrayDeque<Notice> notices = new ArrayDeque<>();

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok", "service", "notify-service");
    }

    @PostMapping("/notify")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public synchronized Map<String, Object> send(@RequestBody Message body) {
        if (body.message() == null || body.message().isBlank() || body.message().length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректное сообщение");
        }
        String text = body.message().replaceAll("[\r\n]", " ");
        if (notices.size() == 100) {
            notices.removeFirst();
        }
        notices.addLast(new Notice(Instant.now(), text));
        LOG.info("УВЕДОМЛЕНИЕ для SMS-шлюза: {}", text);
        return Map.of("sent", true, "total", notices.size());
    }

    @GetMapping("/notifications")
    public synchronized List<Notice> all() {
        return List.copyOf(notices);
    }

    record Message(String message) {}
    record Notice(Instant createdAt, String message) {}
}
