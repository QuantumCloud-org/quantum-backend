package com.alpha.security.crypto;

/**
 * 握手响应（线协议 v1）
 *
 * @param v         协议版本，固定 1
 * @param kid       会话标识，16 随机字节 base64url（无填充）
 * @param serverPub 服务端临时 ECDH 公钥，未压缩点 65 字节 base64
 * @param salt      HKDF salt，32 字节 base64
 * @param expiresIn 会话有效期（秒，滑动）
 * @param sig       签名私钥对 {@code quantum-e2e-v1|clientPub|serverPub|salt|kid} 的 ECDSA-SHA256 签名，P1363（r||s）base64
 */
public record HandshakeResponse(int v, String kid, String serverPub, String salt, long expiresIn, String sig) {
}
