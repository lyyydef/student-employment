/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.help;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;

class HelpCatalogTest {
    private final HelpCatalog catalog = new HelpCatalog(new ObjectMapper());

    @Test
    void publicGuideHasUniqueAnchorsAndUserOnlyDestinations() {
        assertThat(catalog.sections()).extracting(HelpCatalog.Section::id)
                .containsExactly("public", "student", "company", "mobile");
        var anchors = new HashSet<String>();
        for (var section : catalog.sections()) {
            assertThat(anchors.add(section.id())).isTrue();
            for (var article : section.articles()) {
                assertThat(anchors.add(article.id())).isTrue();
                assertThat(article.steps()).hasSizeGreaterThanOrEqualTo(3);
                assertThat(article.entry()).isNotBlank();
                assertThat(article.desktop()).startsWith("/").doesNotStartWith("/admin").doesNotStartWith("//");
                if (article.mobile() != null) {
                    assertThat(article.mobile()).startsWith("/m/");
                }
            }
        }
    }

    @Test
    void returnsStepByStepGuidanceAndSupportsFollowUp() {
        var result = catalog.find("STUDENT", "怎么上传 PDF 并使用 AI 填入？", "");
        assertThat(result.getFirst().id()).isEqualTo("resume-pdf");
        assertThat(result.getFirst().instructions()).contains("编辑简历", "5 MB", "核对", "保存");

        var followUp = catalog.find("COMPANY", "那下一步呢？", "如何重新开放停招职位");
        assertThat(followUp.getFirst().id()).isEqualTo("company-job-maintenance");
    }

    @Test
    void assistantUsesCurrentRoleWhenListingAndSearchingHelp() {
        var student = catalog.overview("STUDENT", "这个平台都有啥功能？");
        assertThat(student).contains("帮助中心", "用智能匹配找岗位").doesNotContain("上传营业执照、更新资料");
        var company = catalog.overview("COMPANY", "有哪些功能？");
        assertThat(company).contains("帮助中心", "发起初试邀约").doesNotContain("新建和编辑结构化简历");
        assertThat(catalog.find("STUDENT", "怎么处理企业停招并重新开放？", ""))
                .noneMatch(article -> article.id().startsWith("company-"));
    }

    @Test
    void studentWorkflowGuidesUseCurrentGroupedDesktopNavigation() {
        assertThat(catalog.find("STUDENT", "招聘沟通入口在哪里？", "").getFirst().instructions())
                .contains("投递与沟通", "招聘沟通");
        assertThat(catalog.find("STUDENT", "智能匹配在哪里？", "").getFirst().instructions())
                .contains("求职助手", "智能匹配");
        assertThat(catalog.find("STUDENT", "怎么看求职日历？", "").getFirst().instructions())
                .contains("日历与活动", "求职日历");
    }

    @Test
    void explicitRoleOverviewCanDescribePublicHelpAcrossRoles() {
        var question = "你知道学生控制台可以做什么吗？";
        assertThat(catalog.overview("ADMIN", question))
                .contains("求职助手", "投递与沟通", "日历与活动", "录用与入职");
        assertThat(catalog.overview("STUDENT", "学生控制台有哪些功能"))
                .contains("招聘沟通", "我的活动");
    }
}
