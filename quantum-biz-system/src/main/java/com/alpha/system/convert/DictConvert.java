package com.alpha.system.convert;

import com.alpha.system.domain.SysDictData;
import com.alpha.system.domain.SysDictType;
import com.alpha.system.dto.request.DictDataCreateRequest;
import com.alpha.system.dto.request.DictDataUpdateRequest;
import com.alpha.system.dto.request.DictTypeCreateRequest;
import com.alpha.system.dto.request.DictTypeUpdateRequest;

public final class DictConvert {

    private DictConvert() {
    }

    public static SysDictType toEntity(DictTypeCreateRequest request) {
        var entity = new SysDictType();
        entity.setDictName(request.dictName());
        entity.setDictType(request.dictType());
        entity.setBusiness(request.business());
        entity.setStatus(request.status());
        entity.setRemark(request.remark());
        return entity;
    }

    public static SysDictType toEntity(DictTypeUpdateRequest request) {
        var entity = new SysDictType();
        entity.setDictName(request.dictName());
        entity.setDictType(request.dictType());
        entity.setBusiness(request.business());
        entity.setStatus(request.status());
        entity.setRemark(request.remark());
        entity.setId(request.id());
        entity.setVersion(request.version());
        return entity;
    }

    public static SysDictData toEntity(DictDataCreateRequest request) {
        var entity = new SysDictData();
        entity.setDictType(request.dictType());
        entity.setDictLabel(request.dictLabel());
        entity.setDictValue(request.dictValue());
        entity.setDictSort(request.dictSort());
        entity.setCssClass(request.cssClass());
        entity.setListClass(request.listClass());
        entity.setIsDefault(request.isDefault());
        entity.setStatus(request.status());
        entity.setRemark(request.remark());
        return entity;
    }

    public static SysDictData toEntity(DictDataUpdateRequest request) {
        var entity = new SysDictData();
        entity.setDictType(request.dictType());
        entity.setDictLabel(request.dictLabel());
        entity.setDictValue(request.dictValue());
        entity.setDictSort(request.dictSort());
        entity.setCssClass(request.cssClass());
        entity.setListClass(request.listClass());
        entity.setIsDefault(request.isDefault());
        entity.setStatus(request.status());
        entity.setRemark(request.remark());
        entity.setId(request.id());
        entity.setVersion(request.version());
        return entity;
    }
}
