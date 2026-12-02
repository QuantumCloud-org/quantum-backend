package com.alpha.security.token;

import com.alpha.framework.entity.LoginUser;

import java.util.Collection;
import java.util.Map;

/**
 * 可选能力：一次加载多个用户的登录身份与权限。
 * <p>
 * UserDetailsService 实现了它时，批量刷新会话缓存只发常数次查询；否则逐个 loadUserByUsername。
 * 不存在的用户名不出现在结果中。
 */
public interface LoginUserBatchLoader {

    Map<String, LoginUser> loadLoginUsers(Collection<String> usernames);
}
