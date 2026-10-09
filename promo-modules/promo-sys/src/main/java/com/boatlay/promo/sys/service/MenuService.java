package com.boatlay.promo.sys.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.sys.cache.PermCacheService;
import com.boatlay.promo.sys.dto.MenuCreateRequest;
import com.boatlay.promo.sys.dto.MenuTreeNodeVO;
import com.boatlay.promo.sys.dto.MenuUpdateRequest;
import com.boatlay.promo.sys.entity.Menu;
import com.boatlay.promo.sys.entity.RoleMenu;
import com.boatlay.promo.sys.mapper.MenuMapper;
import com.boatlay.promo.sys.mapper.RoleMenuMapper;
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
 * 菜单管理：树形查询一次查全表在内存组装，增删改负责层级与权限标识的一致性校验。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MenuService {

    /** 根节点的 parent_id 约定值 */
    private static final long ROOT_PARENT_ID = 0L;

    private final MenuMapper menuMapper;

    private final RoleMenuMapper roleMenuMapper;

    private final PermCacheService permCacheService;

    /** 新增菜单：父节点存在性、权限标识唯一性校验通过后落库。 */
    @Transactional
    public Long create(MenuCreateRequest request) {
        Long parentId = normalizeParentId(request.getParentId());
        requireParentExists(parentId);
        requirePermsUnique(request.getPerms(), null);

        Menu menu = new Menu();
        menu.setParentId(parentId);
        menu.setMenuName(request.getMenuName());
        menu.setPerms(normalizePerms(request.getPerms()));
        menu.setSort(request.getSort() == null ? 0 : request.getSort());
        menu.setStatus(1);
        menuMapper.insert(menu);

        log.info("新增菜单 menuId={} menuName={} parentId={}", menu.getId(), menu.getMenuName(), parentId);
        return menu.getId();
    }

    /**
     * 修改菜单：支持调整层级，移动时校验目标父节点合法且不成环；
     * 权限标识非空时全局唯一，查重排除自身。
     */
    @Transactional
    public void update(Long id, MenuUpdateRequest request) {
        Menu menu = requireMenu(id);
        Long parentId = normalizeParentId(request.getParentId());
        validateMove(id, parentId);
        requirePermsUnique(request.getPerms(), id);

        menu.setParentId(parentId);
        menu.setMenuName(request.getMenuName());
        menu.setPerms(normalizePerms(request.getPerms()));
        menu.setSort(request.getSort());
        menu.setStatus(Integer.valueOf(request.getStatus()));
        menuMapper.updateById(menu);
        // 权限标识/状态变更影响鉴权结果：清掉授权过该菜单的用户的缓存
        permCacheService.evictByMenuId(id);

        log.info("修改菜单 menuId={} parentId={} status={}", id, parentId, request.getStatus());
    }

    /** 删除菜单：存在子节点时拒绝；删除后级联清理角色授权，避免悬空引用。 */
    @Transactional
    public void delete(Long id) {
        Menu menu = requireMenu(id);

        Long children = menuMapper.selectCount(new LambdaQueryWrapper<Menu>()
                .eq(Menu::getParentId, id));
        if (children > 0) {
            throw new BizException(Code.PARAM_INVALID, "存在子菜单，请先删除子节点");
        }

        menuMapper.deleteById(id);
        // 必须先反查再清理授权关联：关联删除后就定位不到受影响的用户
        permCacheService.evictByMenuId(id);
        roleMenuMapper.delete(new LambdaQueryWrapper<RoleMenu>()
                .eq(RoleMenu::getMenuId, id));

        log.info("删除菜单 menuId={} menuName={}", id, menu.getMenuName());
    }

    /** 查询完整菜单树：同级按 sort 升序。 */
    public List<MenuTreeNodeVO> tree() {
        List<Menu> menus = menuMapper.selectList(new LambdaQueryWrapper<Menu>()
                .orderByAsc(Menu::getSort)
                .orderByAsc(Menu::getId));
        return assembleTree(menus);
    }

    /** 平铺菜单列表内存组树：同级顺序沿用入参，父节点缺失时兜底挂根保证节点不丢。 */
    public List<MenuTreeNodeVO> assembleTree(List<Menu> menus) {
        // 第一遍：全量建节点映射，父子处理顺序无关
        Map<Long, MenuTreeNodeVO> nodeMap = new LinkedHashMap<>();
        for (Menu menu : menus) {
            nodeMap.put(menu.getId(), toNode(menu));
        }

        // 第二遍：按 parent_id 挂树
        List<MenuTreeNodeVO> roots = new ArrayList<>();
        for (MenuTreeNodeVO node : nodeMap.values()) {
            if (node.getParentId() == ROOT_PARENT_ID) {
                roots.add(node);
                continue;
            }
            MenuTreeNodeVO parent = nodeMap.get(node.getParentId());
            if (parent != null) {
                parent.getChildren().add(node);
            } else {
                roots.add(node);
            }
        }

        log.info("菜单树组装 节点数={} 根节点数={}", menus.size(), roots.size());
        return roots;
    }

    private MenuTreeNodeVO toNode(Menu menu) {
        MenuTreeNodeVO node = new MenuTreeNodeVO();
        node.setId(menu.getId());
        node.setParentId(menu.getParentId());
        node.setMenuName(menu.getMenuName());
        node.setPerms(menu.getPerms());
        node.setSort(menu.getSort());
        node.setStatus(menu.getStatus());
        return node;
    }

    /** 父节点ID规范化：为空统一按 0（根）处理。 */
    private Long normalizeParentId(Long parentId) {
        return parentId == null ? ROOT_PARENT_ID : parentId;
    }

    /** 权限标识规范化：空白串统一存 null，避免产生不可用的伪权限标识。 */
    private String normalizePerms(String perms) {
        return StringUtils.isBlank(perms) ? null : perms.trim();
    }

    /** 父节点校验：除根节点外，目标父必须存在。 */
    private void requireParentExists(Long parentId) {
        if (parentId != ROOT_PARENT_ID && menuMapper.selectById(parentId) == null) {
            throw new BizException(Code.PARAM_INVALID, "父菜单不存在");
        }
    }

    /** 移动校验：目标父需存在，且不能是自身或自身的后代，防止树结构成环。 */
    private void validateMove(Long menuId, Long parentId) {
        requireParentExists(parentId);
        if (parentId == ROOT_PARENT_ID) {
            return;
        }
        if (parentId.equals(menuId)) {
            throw new BizException(Code.PARAM_INVALID, "父菜单不能是自己");
        }

        // 一次查全表建映射，从目标父沿 parent_id 向上回溯：遇到自身说明目标是自身的后代
        Map<Long, Long> parentOf = menuMapper.selectList(null).stream()
                .collect(Collectors.toMap(Menu::getId, Menu::getParentId));
        Long cursor = parentId;
        while (cursor != null && cursor != ROOT_PARENT_ID) {
            if (cursor.equals(menuId)) {
                throw new BizException(Code.PARAM_INVALID, "不能将菜单移动到自己的子节点下");
            }
            cursor = parentOf.get(cursor);
        }
    }

    /** 权限标识查重：非空时全局唯一，excludeId 用于修改时排除自身。 */
    private void requirePermsUnique(String perms, Long excludeId) {
        String normalized = normalizePerms(perms);
        if (normalized == null) {
            return;
        }
        Long count = menuMapper.selectCount(new LambdaQueryWrapper<Menu>()
                .eq(Menu::getPerms, normalized)
                .ne(excludeId != null, Menu::getId, excludeId));
        if (count > 0) {
            throw new BizException(Code.PARAM_INVALID, "权限标识已存在");
        }
    }

    /** 菜单存在性校验：后续操作的前置条件，不存在直接抛 400。 */
    private Menu requireMenu(Long id) {
        Menu menu = menuMapper.selectById(id);
        if (menu == null) {
            throw new BizException(Code.PARAM_INVALID, "菜单不存在");
        }
        return menu;
    }
}
