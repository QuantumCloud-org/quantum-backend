package com.alpha.security.crypto;

/**
 * 握手请求（线协议 v1）
 *
 * @param v         协议版本，必须为 1
 * @param clientPub 客户端临时 ECDH 公钥，未压缩 P-256 点 65 字节 base64
 */
public record HandshakeRequest(Integer v, String clientPub) {
}
