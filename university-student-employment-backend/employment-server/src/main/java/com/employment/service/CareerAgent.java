/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.common.result.PageQuery;
import com.employment.dto.JobFilters;
import com.employment.service.match.MatchService;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class CareerAgent {
    private final JobService jobs;
    private final StudentCareerService career;
    private final MatchService matching;
    private final JdbcTemplate db;
    private static final Pattern SALARY = Pattern.compile("(\\d{1,6}(?:\\.\\d+)?)\\s*([kK万]|千|元|以上|起薪|起)|(?:月薪|不低于|至少)\\s*(\\d{3,6})");
    public record Search(@Size(max=300) String question,boolean preference,@Size(max=60) String keyword,
                         @Size(max=40) String city,@jakarta.validation.constraints.Pattern(regexp="实习|兼职|全职|") String jobType,
                         @Min(0) @Max(1000000) Integer minSalary,@Size(max=50) String industry) {}
    public record Report(Search filters,long total,List<MatchService.Ranked> results) {}

    @Transactional(readOnly=true)
    public Report search(long userId,Search input) {
        Search search = input;
        if (input.preference) {
            var pref=career.preference(userId);
            search=new Search(null,false,pref.positionName(),pref.city(),pref.jobType(),pref.minSalary(),pref.industry());
        } else if (input.question!=null && !input.question.isBlank()) {
            search=parse(input.question.strip());
        }
        var filters = new JobFilters();
        filters.setCity(search.city);
        filters.setJobType(search.jobType);
        filters.setMinSalary(search.minSalary);
        filters.setIndustry(search.industry);
        var page = new PageQuery();
        page.setPageSize(100);
        page.setKeyword(search.keyword);
        var matches=jobs.pageApproved(page,filters);
        var live=matches.getList().stream().filter(j -> j.isRecruiting() && j.isCompanyPublished()).toList();
        return new Report(search,matches.getTotal(),matching.rank(userId,live));
    }

    private Search parse(String text) {
        var cities = new ArrayList<>(List.of("北京","上海","广州","深圳","福州","厦门","南京","杭州","武汉","成都","重庆","苏州","西安","长沙","天津","青岛","宁波","泉州"));
        cities.addAll(db.queryForList("SELECT DISTINCT city FROM job WHERE audit_status='APPROVED' AND city IS NOT NULL AND city<>''",String.class));
        String city=cities.stream().map(c->c.replaceFirst("市$","")).filter(c->!c.isBlank() && text.contains(c))
                .max(Comparator.comparingInt(String::length)).orElse("");
        String type=List.of("实习","全职","兼职").stream().filter(text::contains).findFirst().orElse("");
        var salary=SALARY.matcher(text);
        Integer minimum=null;
        if (salary.find()) {
            int factor=switch (Objects.toString(salary.group(2),"")) {
                case "K","k","千" -> 1000;
                case "万" -> 10000;
                default -> 1;
            };
            minimum=(int)Math.min(1000000,Double.parseDouble(salary.group(1)==null?salary.group(3):salary.group(1))*factor);
        }
        var terms=new LinkedHashSet<String>();
        for (var tag : JobDiscovery.TAGS) {
            if (tag.pattern().matcher(text).find() && terms.size()<3) terms.add(tag.view().label());
        }
        // Keep explicit technology names outside the tag catalog, including mixed queries.
        String remainder = salary.replaceAll(" ");
        if (!city.isEmpty()) remainder = remainder.replace(city, " ");
        var words = Pattern.compile("[A-Za-z][A-Za-z0-9.+#_-]*").matcher(remainder);
        while (words.find() && terms.size()<3) {
            String word = words.group().replaceFirst("[.-]+$", "");
            if (word.length()>40 || word.equalsIgnoreCase("offer") || word.equalsIgnoreCase("RMB")) continue;
            boolean covered = JobDiscovery.TAGS.stream().anyMatch(tag -> terms.contains(tag.view().label())
                    && tag.names().stream().anyMatch(alias -> alias.contains(JobDiscovery.normalize(word))));
            if (!covered && String.join(" ",terms).length()+word.length()<60) terms.add(word);
        }
        String keyword=String.join(" ",terms);
        if (keyword.isEmpty() && city.isEmpty() && type.isEmpty() && minimum==null) {
            keyword=text.replaceAll("帮我|想找|推荐|适合我|匹配|简历|找|岗位|职位|工作|哪些|一些|优先|的|[，。！？]","").strip();
            if (keyword.length()>60) keyword=keyword.substring(0,60);
        }
        return new Search(null,false,keyword,city,type,minimum,"");
    }
}
