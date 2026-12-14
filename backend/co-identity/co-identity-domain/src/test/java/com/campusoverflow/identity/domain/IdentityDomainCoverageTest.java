package com.campusoverflow.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campusoverflow.shared.domain.BusinessRuleException;
import com.campusoverflow.shared.security.Actor;
import com.campusoverflow.shared.security.Role;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 身份领域补充用例：聚合重建、管理操作、可选字段裁剪与只读视图。 */
class IdentityDomainCoverageTest {

    private static final Instant NOW = Instant.parse("2026-09-01T08:00:00Z");
    private static final Actor ADMIN = new Actor(1, "admin", Role.ADMIN);
    private static final Actor TEACHER = new Actor(5, "王老师", Role.TEACHER);

    private static User student() {
        User u = User.register("2023001217", "小明", "ming@campus.edu", "hash", "计算机工程学院", "计科2301", NOW);
        u.assignId(10);
        return u;
    }

    @Test
    @DisplayName("用户聚合暴露全部只读视图")
    void userExposesAllReadOnlyViews() {
        User u = student();

        assertThat(u.id()).isEqualTo(10L);
        assertThat(u.username()).isEqualTo("2023001217");
        assertThat(u.displayName()).isEqualTo("小明");
        assertThat(u.email()).isEqualTo("ming@campus.edu");
        assertThat(u.passwordHash()).isEqualTo("hash");
        assertThat(u.role()).isEqualTo(Role.STUDENT);
        assertThat(u.status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(u.verified()).isFalse();
        assertThat(u.college()).isEqualTo("计算机工程学院");
        assertThat(u.className()).isEqualTo("计科2301");
        assertThat(u.createdAt()).isEqualTo(NOW);
        assertThat(u.version()).isZero();
    }

    @Test
    @DisplayName("主键只能分配一次")
    void assignIdIsOneShot() {
        User u = student();

        assertThatThrownBy(() -> u.assignId(11)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ID 已分配");
    }

    @Test
    @DisplayName("管理员可改角色与禁用账号，被禁用的账号不能登录")
    void adminCanChangeRoleAndDisable() {
        User u = student();

        u.changeRole(ADMIN, Role.TA);
        assertThat(u.role()).isEqualTo(Role.TA);

        u.disable(ADMIN);
        assertThat(u.status()).isEqualTo(UserStatus.DISABLED);
        assertThat(u.canLogin()).isFalse();
    }

    @Test
    @DisplayName("管理员不能禁用自己")
    void adminCannotDisableSelf() {
        User self = User.reconstitute(1L, "admin01", "admin", "a@b.cn", "h", Role.ADMIN, UserStatus.ACTIVE,
                true, null, null, NOW, 0);

        assertThatThrownBy(() -> self.disable(ADMIN)).isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("不能禁用自己的账号");
    }

    @Test
    @DisplayName("未持久化的用户不能执行管理操作")
    void unsavedUserCannotBeManaged() {
        User u = User.register("2023001218", "小红", "hong@campus.edu", "hash", null, null, NOW);

        assertThatThrownBy(() -> u.changeRole(ADMIN, Role.TA)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("尚未持久化");
    }

    @Test
    @DisplayName("可选字段超长时按 50 字裁剪，空白视为未填")
    void optionalFieldsAreTrimmedOrDropped() {
        String longCollege = "计".repeat(60);
        User u = User.register("2023001219", "小刚", "gang@campus.edu", "hash", "  " + longCollege + "  ",
                "   ", NOW);

        assertThat(u.college()).hasSize(50);
        assertThat(u.className()).isNull();
    }

    @Test
    @DisplayName("课程重建后可分配主键并读取全部字段")
    void courseReconstituteAssignIdAndViews() {
        Course c = Course.reconstitute(7L, "DS-101", "数据结构", "2026-秋", 5L, NOW);

        assertThat(c.id()).isEqualTo(7L);
        assertThat(c.code()).isEqualTo("DS-101");
        assertThat(c.name()).isEqualTo("数据结构");
        assertThat(c.term()).isEqualTo("2026-秋");
        assertThat(c.teacherId()).isEqualTo(5L);
        assertThat(c.createdAt()).isEqualTo(NOW);

        Course fresh = Course.create(TEACHER, "os-201", "操作系统", "2027-春", NOW);
        fresh.assignId(8L);
        assertThat(fresh.id()).isEqualTo(8L);
        assertThat(fresh.code()).isEqualTo("OS-201");
        assertThatThrownBy(() -> fresh.assignId(9L)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("课程代码格式非法时抛 ID-1010")
    void courseRejectsInvalidCode() {
        assertThatThrownBy(() -> Course.create(TEACHER, "D S", "数据结构", "2026-秋", NOW))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("课程代码");
    }

    @Test
    @DisplayName("课程成员关系可按持久化状态重建并读取")
    void courseMemberReconstituteAndViews() {
        CourseMember m = CourseMember.reconstitute(7L, 5L, CourseRole.TA, NOW);

        assertThat(m.courseId()).isEqualTo(7L);
        assertThat(m.userId()).isEqualTo(5L);
        assertThat(m.role()).isEqualTo(CourseRole.TA);
        assertThat(m.joinedAt()).isEqualTo(NOW);
        assertThat(m.role().canManage()).isTrue();
        assertThat(CourseRole.STUDENT.canManage()).isFalse();
    }
}
