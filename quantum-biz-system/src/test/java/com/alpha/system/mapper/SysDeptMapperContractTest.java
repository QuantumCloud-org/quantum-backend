package com.alpha.system.mapper;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SysDeptMapperContractTest {

    @Test
    void childAncestorsAreRewrittenOnlyAtTheExactPrefixOfLiveRows() throws Exception {
        var statement = readMapper().getMappedStatement(SysDeptMapper.class.getName() + ".updateChildrenAncestors");
        String sql = statement.getBoundSql(Map.of("oldAncestors", "0,1", "newAncestors", "0,2")).getSql()
                .replaceAll("\\s+", " ");

        // REPLACE 会把 "0,1" 也替换进 "0,10,1..." 之类的中间片段
        assertThat(sql).doesNotContainIgnoringCase("REPLACE(")
                .contains("SET ancestors = ? || substr(ancestors, length(?) + 1)")
                .contains("update_time = CURRENT_TIMESTAMP")
                .contains("(ancestors = ? OR ancestors LIKE (? || ',%'))")
                .contains("deleted = 0");
    }

    private Configuration readMapper() throws Exception {
        var config = new Configuration();
        String resource = "mapper/SysDeptMapper.xml";
        try (var xml = getClass().getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(xml, config, resource, config.getSqlFragments()).parse();
        }
        return config;
    }
}
