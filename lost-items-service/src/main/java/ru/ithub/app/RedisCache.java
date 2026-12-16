package ru.ithub.app;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class RedisCache {
    private static final Logger LOG = LoggerFactory.getLogger(RedisCache.class);
    private final String host;

    RedisCache(@Value("${REDIS_HOST:redis}") String host) {
        this.host = host;
    }

    Optional<String> command(String... args) {
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, 6379), 500);
            socket.setSoTimeout(500);
            var out = socket.getOutputStream();
            out.write(("*" + args.length + "\r\n").getBytes(StandardCharsets.US_ASCII));
            for (String arg : args) {
                byte[] bytes = arg.getBytes(StandardCharsets.UTF_8);
                out.write(("$" + bytes.length + "\r\n").getBytes(StandardCharsets.US_ASCII));
                out.write(bytes);
                out.write(new byte[]{'\r', '\n'});
            }
            out.flush();

            var in = new BufferedInputStream(socket.getInputStream());
            int type = in.read();
            String line = readLine(in);
            if (type == '+' || type == ':') {
                return Optional.of(line);
            }
            if (type != '$') {
                throw new IOException("Unexpected Redis response");
            }
            int length = Integer.parseInt(line);
            if (length == -1) {
                return Optional.empty();
            }
            byte[] data = in.readNBytes(length);
            if (data.length != length || in.read() != '\r' || in.read() != '\n') {
                throw new EOFException("Incomplete Redis response");
            }
            return Optional.of(new String(data, StandardCharsets.UTF_8));
        } catch (IOException | NumberFormatException error) {
            LOG.warn("Кэш Redis недоступен: {}", error.getMessage());
            return Optional.empty();
        }
    }

    private String readLine(InputStream input) throws IOException {
        var line = new ByteArrayOutputStream();
        int value;
        while ((value = input.read()) >= 0 && value != '\r' && line.size() < 512) {
            line.write(value);
        }
        if (value != '\r' || input.read() != '\n') {
            throw new EOFException("Incomplete Redis header");
        }
        return line.toString(StandardCharsets.US_ASCII);
    }
}
