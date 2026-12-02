package com.alpha.system.service.impl;

import com.alpha.cache.constant.CacheKeyConstant;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.exception.BizException;
import com.alpha.system.domain.SysDictType;
import com.alpha.system.dto.request.DictTypeQuery;
import com.alpha.system.mapper.SysDictDataMapper;
import com.alpha.system.mapper.SysDictTypeMapper;
import com.alpha.system.service.ISysDictTypeService;
import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryCondition;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.alpha.system.domain.table.SysDictDataTableDef.SYS_DICT_DATA;
import static com.alpha.system.domain.table.SysDictTypeTableDef.SYS_DICT_TYPE;

/**
 * 字典类型服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SysDictTypeServiceImpl extends ServiceImpl<SysDictTypeMapper, SysDictType> implements ISysDictTypeService {

    private final SysDictDataMapper dictDataMapper;
    private final CacheManager cacheManager;

    @Override
    public Page<SysDictType> selectDictTypePage(DictTypeQuery query) {
        QueryWrapper wrapper = buildQueryWrapper(query);
        return page(new Page<>(query.getPageNum(), query.getPageSize()), wrapper);
    }

    @Override
    public List<SysDictType> selectAllDictTypes() {
        QueryWrapper wrapper = QueryWrapper.create().where(visibleTypeCondition()).orderBy(SYS_DICT_TYPE.CREATE_TIME.desc());
        return list(wrapper);
    }

    @Override
    public SysDictType selectDictTypeById(Long dictId) {
        return getOne(QueryWrapper.create().where(SYS_DICT_TYPE.ID.eq(dictId)).and(visibleTypeCondition()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long insertDictType(SysDictType dictType) {
        assertWritableBusiness(dictType.getBusiness());
        if (!checkDictTypeUnique(dictType.getDictType(), null)) {
            throw new BizException("字典类型已存在");
        }

        save(dictType);
        DictCacheEviction.clearAfterCommit(cacheManager);
        return dictType.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateDictType(SysDictType dictType) {
        SysDictType oldDict = getById(dictType.getId());
        if (oldDict == null) {
            throw new BizException(ResultCode.DATA_NOT_FOUND, "字典类型不存在");
        }
        assertWritableBusiness(oldDict.getBusiness());
        assertWritableBusiness(dictType.getBusiness());
        // 如果字典类型变更，同步更新字典数据
        if (!oldDict.getDictType().equals(dictType.getDictType())) {
            // 这里可以考虑更新字典数据的 dict_type 字段
            // 为简化处理，暂不支持修改字典类型
            throw new BizException("不支持修改字典类型");
        }

        if (!updateById(dictType)) {
            throw new BizException(ResultCode.DATA_CONFLICT, "字典类型已变更，请刷新后重试");
        }
        DictCacheEviction.clearAfterCommit(cacheManager);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteDictTypeByIds(List<Long> dictIds) {
        // 一次取出全部字典类型、一次删除其数据；仍按入参顺序校验权限
        Map<Long, SysDictType> types = dictIds.isEmpty() ? Map.of() : listByIds(dictIds).stream()
                .collect(Collectors.toMap(SysDictType::getId, Function.identity()));
        var typeKeys = new ArrayList<String>();
        for (Long dictId : dictIds) {
            SysDictType dictType = types.get(dictId);
            if (dictType == null) {
                continue;
            }

            assertWritableBusiness(dictType.getBusiness());
            typeKeys.add(dictType.getDictType());
        }
        if (!typeKeys.isEmpty()) {
            dictDataMapper.deleteByQuery(QueryWrapper.create().where(SYS_DICT_DATA.DICT_TYPE.in(typeKeys)));
        }

        DictCacheEviction.clearAfterCommit(cacheManager);
        return removeByIds(dictIds);
    }

    @Override
    public boolean checkDictTypeUnique(String dictType, Long excludeId) {
        QueryWrapper wrapper = QueryWrapper.create().where(SYS_DICT_TYPE.DICT_TYPE.eq(dictType)).and(SYS_DICT_TYPE.ID.ne(excludeId).when(excludeId != null));
        return !exists(wrapper);
    }

    @Override
    @CacheEvict(value = CacheKeyConstant.SYS_DICT, allEntries = true)
    public void refreshCache() {
        log.info("刷新字典缓存");
    }

    /**
     * 构建查询条件
     */
    private QueryWrapper buildQueryWrapper(DictTypeQuery query) {
        QueryWrapper wrapper = QueryWrapper.create().where(visibleTypeCondition());

        if (StringUtils.hasText(query.getDictName())) {
            wrapper.and(SYS_DICT_TYPE.DICT_NAME.like(query.getDictName()));
        }
        if (StringUtils.hasText(query.getDictType())) {
            wrapper.and(SYS_DICT_TYPE.DICT_TYPE.like(query.getDictType()));
        }
        if (query.getStatus() != null) {
            wrapper.and(SYS_DICT_TYPE.STATUS.eq(query.getStatus()));
        }
        if (StringUtils.hasText(query.getBusiness())) {
            wrapper.and(SYS_DICT_TYPE.BUSINESS.eq(query.getBusiness()));
        }
        wrapper.orderBy(SYS_DICT_TYPE.CREATE_TIME.desc());
        return wrapper;
    }

    static QueryCondition visibleTypeCondition() {
        var condition = SYS_DICT_TYPE.DELETED.eq(0);
        if (!UserContext.isAdmin()) {
            condition = condition.and(SYS_DICT_TYPE.BUSINESS.ne("admin").or(SYS_DICT_TYPE.BUSINESS.isNull()));
        }
        return condition;
    }

    private static void assertWritableBusiness(String business) {
        if ("admin".equals(business) && !UserContext.isAdmin()) {
            throw new BizException(ResultCode.ACCESS_DENIED, "无权操作管理员字典");
        }
    }
}
