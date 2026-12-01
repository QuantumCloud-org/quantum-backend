package com.alpha.security.crypto;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * 以解密后的明文（UTF-8 JSON，可为空）替换请求体，下游过滤器与 Controller 只看到明文。
 */
class E2eRequestWrapper extends HttpServletRequestWrapper {

    private static final String CONTENT_LENGTH = "Content-Length";

    private final byte[] plaintext;

    E2eRequestWrapper(HttpServletRequest request, byte[] plaintext) {
        super(request);
        this.plaintext = plaintext;
    }

    @Override
    public ServletInputStream getInputStream() {
        ByteArrayInputStream input = new ByteArrayInputStream(plaintext);
        return new ServletInputStream() {
            @Override
            public boolean isFinished() {
                return input.available() == 0;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener listener) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int read() {
                return input.read();
            }

            @Override
            public int read(byte[] b, int off, int len) {
                return input.read(b, off, len);
            }
        };
    }

    @Override
    public BufferedReader getReader() {
        return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
    }

    @Override
    public String getCharacterEncoding() {
        return StandardCharsets.UTF_8.name();
    }

    @Override
    public int getContentLength() {
        return plaintext.length;
    }

    @Override
    public long getContentLengthLong() {
        return plaintext.length;
    }

    @Override
    public String getHeader(String name) {
        return CONTENT_LENGTH.equalsIgnoreCase(name) ? String.valueOf(plaintext.length) : super.getHeader(name);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
        return CONTENT_LENGTH.equalsIgnoreCase(name)
                ? Collections.enumeration(List.of(String.valueOf(plaintext.length)))
                : super.getHeaders(name);
    }
}
