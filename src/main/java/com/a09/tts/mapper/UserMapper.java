package com.a09.tts.mapper;

import com.a09.tts.pojo.User;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 *与用户注册登录操作相关的Mapper层接口
 *
 * @author WSH
 * @version 1.0 用户注册相关接口
 *          1.1 用户登陆相关接口
 *
 */

@Mapper
public interface UserMapper {

    /**
     * 用于用户注册的mapper代码
     *
     * @param user
     * @return 注册操作影响的行数，成功为 1，失败为 0。
     */
    @Insert("INSERT INTO user(username, phone, password, permission, role, status) " +
            "VALUES (#{username}, #{phone}, #{passwordHash}, FALSE, #{role}, #{status})")
    @org.apache.ibatis.annotations.Options(useGeneratedKeys = true, keyProperty = "userId")
    public int register(User user);

    /**
     * 用于根据用户名查询用户信息，同时也可以用于检测注册的用户名是否已存在
     *
     * @param username
     * @return 指定用户名的实体类
     */
    @Select("SELECT user_id, username, phone, password AS password_hash, role, status, created_at, updated_at " +
            "FROM user WHERE username = #{username}")
    public User findByUsername(String username);

    @Select("SELECT user_id, username, phone, password AS password_hash, role, status, created_at, updated_at " +
            "FROM user WHERE user_id = #{userId}")
    User findById(Integer userId);

    @Select("SELECT user_id, username, phone, password AS password_hash, role, status, created_at, updated_at " +
            "FROM user WHERE phone = #{phone}")
    User findByPhone(String phone);

    /**
     * 用于用户登录
     *
     * @param username
     * @return 返回用户名对应的密码用于验证
     */
    @Select("SELECT password FROM user WHERE username = #{username}")
    public String login(String username);

    @Update("UPDATE user SET password = #{passwordHash} WHERE user_id = #{userId}")
    int updatePassword(@org.apache.ibatis.annotations.Param("userId") Integer userId,
                       @org.apache.ibatis.annotations.Param("passwordHash") String passwordHash);

    @Update("UPDATE user SET role = #{role} WHERE user_id = #{userId}")
    int updateRole(@org.apache.ibatis.annotations.Param("userId") Integer userId,
                   @org.apache.ibatis.annotations.Param("role") com.a09.tts.auth.Role role);
}
