package com.alpha.security.crypto;

import com.alpha.framework.entity.Result;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.util.ServletJsonWriter;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import org.springframework.http.HttpHeaders;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

/**
 * 缓冲下游写出的明文响应，由 {@link E2eCryptoFilter} 在链返回后整体加密写出。
 * <p>
 * 明文统一按 UTF-8 写入；Content-Length 由加密后的长度决定，下游设置的值被忽略；
 * sendError 不交给容器的错误页（那会绕过加密明文写出），而是在缓冲区内写成标准 Result；
 * sendRedirect 同理不下发明文 Location，目标地址写进加密的 Result；
 * 明文超过缓冲上限时丢弃已缓冲内容并停止缓冲，由过滤器改写为系统错误。
 */
class E2eResponseWrapper extends HttpServletResponseWrapper {

    private final ServletJsonWriter jsonWriter;
    private final int maxBytes;
    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    private final ServletOutputStream output = new BufferOutputStream();
    private PrintWriter writer;
    private boolean closed;
    private boolean overflowed;

    E2eResponseWrapper(HttpServletResponse response, ServletJsonWriter jsonWriter, int maxBytes) {
        super(response);
        this.jsonWriter = jsonWriter;
        this.maxBytes = maxBytes;
    }

    @Override
    public ServletOutputStream getOutputStream() {
        return output;
    }

    @Override
    public PrintWriter getWriter() {
        if (writer == null) {
            writer = new PrintWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8));
        }
        return writer;
    }

    @Override
    public String getCharacterEncoding() {
        return StandardCharsets.UTF_8.name();
    }

    @Override
    public void setContentLength(int len) {
        // 由加密后的长度决定
    }

    @Override
    public void setContentLengthLong(long len) {
        // 由加密后的长度决定
    }

    @Override
    public void setHeader(String name, String value) {
        if (!HttpHeaders.CONTENT_LENGTH.equalsIgnoreCase(name)) {
            super.setHeader(name, value);
        }
    }

    @Override
    public void addHeader(String name, String value) {
        if (!HttpHeaders.CONTENT_LENGTH.equalsIgnoreCase(name)) {
            super.addHeader(name, value);
        }
    }

    @Override
    public void setIntHeader(String name, int value) {
        if (!HttpHeaders.CONTENT_LENGTH.equalsIgnoreCase(name)) {
            super.setIntHeader(name, value);
        }
    }

    @Override
    public void addIntHeader(String name, int value) {
        if (!HttpHeaders.CONTENT_LENGTH.equalsIgnoreCase(name)) {
            super.addIntHeader(name, value);
        }
    }

    @Override
    public void flushBuffer() {
        flushWriter();
    }

    @Override
    public boolean isCommitted() {
        return closed;
    }

    @Override
    public void resetBuffer() {
        flushWriter();
        buffer.reset();
    }

    @Override
    public void reset() {
        super.reset();
        resetBuffer();
        closed = false;
    }

    @Override
    public void sendError(int sc) throws IOException {
        sendError(sc, null);
    }

    /** 错误消息可能含内部细节，不回显，只按状态码写标准 Result。 */
    @Override
    public void sendError(int sc, String msg) throws IOException {
        writeError(sc, errorResult(sc));
    }

    @Override
    public void sendRedirect(String location) throws IOException {
        sendRedirect(location, HttpServletResponse.SC_FOUND, true);
    }

    @Override
    public void sendRedirect(String location, boolean clearBuffer) throws IOException {
        sendRedirect(location, HttpServletResponse.SC_FOUND, clearBuffer);
    }

    @Override
    public void sendRedirect(String location, int sc) throws IOException {
        sendRedirect(location, sc, true);
    }

    /** 不设置明文 Location 头：状态码保留，目标地址放进加密的 Result（code = 状态码，data = 目标地址）。 */
    @Override
    public void sendRedirect(String location, int sc, boolean clearBuffer) throws IOException {
        Result<String> result = Result.fail(sc, "redirect");
        result.setData(location);
        writeError(sc, result);
    }

    /** 明文是否超过缓冲上限。 */
    boolean overflowed() {
        flushWriter();
        return overflowed;
    }

    /** 下游未处理的异常：丢弃已写出的部分内容，改写为系统错误。 */
    void failWithSystemError() throws IOException {
        writeError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, Result.fail(ResultCode.SYSTEM_ERROR));
    }

    /** 下游写出的明文（UTF-8）。 */
    byte[] plaintext() {
        flushWriter();
        return buffer.toByteArray();
    }

    private void writeError(int status, Result<?> result) throws IOException {
        resetBuffer();
        closed = false;
        jsonWriter.write(this, status, result);
        flushWriter();
        closed = true;
    }

    private static Result<?> errorResult(int status) {
        ResultCode code = ResultCode.of(status);
        return code.getCode() == status ? Result.fail(code) : Result.fail(status, ResultCode.OPERATION_FAILED.getMessage());
    }

    private void flushWriter() {
        if (writer != null) {
            writer.flush();
        }
    }

    private final class BufferOutputStream extends ServletOutputStream {

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setWriteListener(WriteListener listener) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void write(int b) {
            if (!closed && fits(1)) {
                buffer.write(b);
            }
        }

        @Override
        public void write(byte[] b, int off, int len) {
            if (!closed && fits(len)) {
                buffer.write(b, off, len);
            }
        }

        private boolean fits(int len) {
            if (buffer.size() + (long) len <= maxBytes) {
                return true;
            }
            overflowed = true;
            closed = true;
            buffer.reset();
            return false;
        }
    }
}
