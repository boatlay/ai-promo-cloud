package com.boatlay.promo.goods.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.goods.dto.CategoryCreateRequest;
import com.boatlay.promo.goods.dto.CategoryTreeNodeVO;
import com.boatlay.promo.goods.dto.CategoryUpdateRequest;
import com.boatlay.promo.goods.entity.Category;
import com.boatlay.promo.goods.entity.Spu;
import com.boatlay.promo.goods.mapper.CategoryMapper;
import com.boatlay.promo.goods.mapper.SpuMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 类目管理：平台级共享的检索维度，全局唯一一份，商家只选用不自建。
 * 树形查询一次查全表在内存组装，增删改负责层级一致性校验（与菜单树同一套规则）。
 *
 * <p>表已去掉 tenant_id：类目跨商家共用，组树、层级校验、名下商品统计都是全平台口径。
 * 删除的把关也因此变严——任何一个租户的商品还挂在这个类目上就不能删，否则会把别人正在
 * 用的检索节点抽走。写权限收在平台管理员手里（见建表脚本与角色绑定），这里只做数据一致性校验。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CategoryService {

    /** 根节点的 parent_id 约定值 */
    private static final long ROOT_PARENT_ID = 0L;

    private final CategoryMapper categoryMapper;

    private final SpuMapper spuMapper;

    /** 新增类目：父节点存在性校验通过后落库。 */
    @Transactional
    public Long create(CategoryCreateRequest request) {
        Long parentId = normalizeParentId(request.getParentId());
        requireParentExists(parentId);

        Category category = new Category();
        category.setParentId(parentId);
        category.setName(request.getName());
        category.setSort(request.getSort() == null ? 0 : request.getSort());
        category.setStatus(1);
        categoryMapper.insert(category);

        log.info("新增类目 categoryId={} name={} parentId={}", category.getId(), category.getName(), parentId);
        return category.getId();
    }

    /** 修改类目：支持调整层级，移动时校验目标父节点合法且不成环。 */
    @Transactional
    public void update(Long id, CategoryUpdateRequest request) {
        Category category = requireCategory(id);
        Long parentId = normalizeParentId(request.getParentId());
        validateMove(id, parentId);

        category.setParentId(parentId);
        category.setName(request.getName());
        category.setSort(request.getSort());
        category.setStatus(Integer.valueOf(request.getStatus()));
        categoryMapper.updateById(category);

        log.info("修改类目 categoryId={} parentId={} status={}", id, parentId, request.getStatus());
    }

    /** 删除类目：存在子类目或名下（全平台）商品时拒绝删除，防止删除后商品失去归属。 */
    @Transactional
    public void delete(Long id) {
        Category category = requireCategory(id);

        Long children = categoryMapper.selectCount(new LambdaQueryWrapper<Category>()
                .eq(Category::getParentId, id));
        if (children > 0) {
            throw new BizException(Code.PARAM_INVALID, "存在子类目，请先删除子节点");
        }
        // 类目全局共享，商品统计不能带租户条件：任一租户的商品还在用这个类目就不能删，
        // 否则把检索节点抽走会让别家正在挂的商品失去归属
        Long spus = spuMapper.selectCount(new LambdaQueryWrapper<Spu>()
                .eq(Spu::getCategoryId, id));
        if (spus > 0) {
            throw new BizException(Code.PARAM_INVALID, "类目下存在商品，请先移除或调整商品类目");
        }

        categoryMapper.deleteById(id);

        log.info("删除类目 categoryId={} name={}", id, category.getName());
    }

    /** 查询全平台类目树：同级按 sort 升序。 */
    public List<CategoryTreeNodeVO> tree() {
        List<Category> categories = categoryMapper.selectList(new LambdaQueryWrapper<Category>()
                .orderByAsc(Category::getSort)
                .orderByAsc(Category::getId));
        return assembleTree(categories);
    }

    /** 平铺类目列表内存组树：同级顺序沿用入参，父节点缺失时兜底挂根保证节点不丢。 */
    private List<CategoryTreeNodeVO> assembleTree(List<Category> categories) {
        // 第一遍：全量建节点映射，父子处理顺序无关
        Map<Long, CategoryTreeNodeVO> nodeMap = new LinkedHashMap<>();
        for (Category category : categories) {
            nodeMap.put(category.getId(), toNode(category));
        }

        // 第二遍：按 parent_id 挂树
        List<CategoryTreeNodeVO> roots = new ArrayList<>();
        for (CategoryTreeNodeVO node : nodeMap.values()) {
            if (node.getParentId() == ROOT_PARENT_ID) {
                roots.add(node);
                continue;
            }
            CategoryTreeNodeVO parent = nodeMap.get(node.getParentId());
            if (parent != null) {
                parent.getChildren().add(node);
            } else {
                roots.add(node);
            }
        }

        log.info("类目树组装 节点数={} 根节点数={}", categories.size(), roots.size());
        return roots;
    }

    private CategoryTreeNodeVO toNode(Category category) {
        CategoryTreeNodeVO node = new CategoryTreeNodeVO();
        node.setId(category.getId());
        node.setParentId(category.getParentId());
        node.setName(category.getName());
        node.setSort(category.getSort());
        node.setStatus(category.getStatus());
        return node;
    }

    /** 父节点ID规范化：为空统一按 0（根）处理。 */
    private Long normalizeParentId(Long parentId) {
        return parentId == null ? ROOT_PARENT_ID : parentId;
    }

    /** 父节点校验：除根节点外，目标父必须存在（全局唯一一份，不再区分归属）。 */
    private void requireParentExists(Long parentId) {
        if (parentId == ROOT_PARENT_ID) {
            return;
        }
        Category parent = categoryMapper.selectById(parentId);
        if (parent == null) {
            throw new BizException(Code.PARAM_INVALID, "父类目不存在");
        }
    }

    /** 移动校验：目标父需存在，且不能是自身或自身的后代，防止树结构成环。 */
    private void validateMove(Long categoryId, Long parentId) {
        requireParentExists(parentId);
        if (parentId == ROOT_PARENT_ID) {
            return;
        }
        if (parentId.equals(categoryId)) {
            throw new BizException(Code.PARAM_INVALID, "父类目不能是自己");
        }

        // 一次查全表建映射，从目标父沿 parent_id 向上回溯：遇到自身说明目标是自身的后代
        Map<Long, Long> parentOf = categoryMapper.selectList(new LambdaQueryWrapper<Category>()).stream()
                .collect(Collectors.toMap(Category::getId, Category::getParentId));
        Long cursor = parentId;
        while (cursor != null && cursor != ROOT_PARENT_ID) {
            if (cursor.equals(categoryId)) {
                throw new BizException(Code.PARAM_INVALID, "不能将类目移动到自己的子节点下");
            }
            cursor = parentOf.get(cursor);
        }
    }

    /** 类目存在性校验：后续操作的前置条件，不存在直接抛 400。 */
    private Category requireCategory(Long id) {
        Category category = categoryMapper.selectById(id);
        if (category == null) {
            throw new BizException(Code.PARAM_INVALID, "类目不存在");
        }
        return category;
    }
}
