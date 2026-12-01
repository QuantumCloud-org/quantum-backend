-- 1. 创建数据库
CREATE DATABASE 数据库名;

-- 2. 创建用户（带登录权限）
CREATE USER 用户名 WITH PASSWORD '密码';

-- 3. 授权：连接数据库
GRANT ALL PRIVILEGES ON DATABASE 数据库名 TO 用户名;

-- 连接到新库后继续授权（\c 用户名）
-- 以下需要在 用户名 数据库内执行：

-- 4. 授权 public schema
GRANT ALL ON SCHEMA public TO 用户名;
ALTER SCHEMA public OWNER TO 用户名;

-- 5. 对现有对象授权
GRANT ALL PRIVILEGES ON ALL TABLES IN SCHEMA public TO 用户名;
GRANT ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public TO 用户名;
GRANT ALL PRIVILEGES ON ALL FUNCTIONS IN SCHEMA public TO 用户名;

-- 6. 设置默认权限（未来创建的对象自动授权）
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON TABLES TO 用户名;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON SEQUENCES TO 用户名;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON FUNCTIONS TO 用户名;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON TYPES TO 用户名;

-- 7. 以 用户名 身份导入表结构与种子数据（表 owner 即导入用户）
-- deploy/init.sql 是唯一 schema 源，不提供增量迁移；重复导入会 DROP 重建全部表并重置种子数据
\i deploy/init.sql
