package com.alpha.security.crypto;

/**
 * 握手协商出的会话：AES-256 密钥与绑定的设备标识
 */
public record E2eSession(byte[] key, String deviceId) {
}
