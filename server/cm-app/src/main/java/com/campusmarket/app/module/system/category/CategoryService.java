package com.campusmarket.app.module.system.category;

import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 分类服务。
 *
 * <p>{@code onSaleCount} 依赖 token 里的 {@code schoolId}（未选校为 0），
 * 因此这个接口虽然免鉴权，但**带了合法 token 时结果会不同**——这也是白名单接口仍要解析身份的原因。
 */
@Service
public class CategoryService {

    private final CategoryMapper categoryMapper;

    public CategoryService(CategoryMapper categoryMapper) {
        this.categoryMapper = categoryMapper;
    }

    public CategoryVO.ListResult list(Integer schoolId) {
        List<Category> categories = categoryMapper.selectAllActive();

        Map<Integer, Long> counts = new HashMap<>();
        if (schoolId != null && schoolId > 0) {
            for (CategoryCount row : categoryMapper.countOnSaleBySchool(schoolId)) {
                counts.put(row.getCategoryId(), row.getCnt() == null ? 0L : row.getCnt());
            }
        }

        List<CategoryVO.Item> items = categories.stream()
                .map(c -> new CategoryVO.Item(c.getId(), c.getName(), c.getIcon(),
                        toCount(counts.get(c.getId()))))
                .toList();
        return new CategoryVO.ListResult(items);
    }

    /** COUNT(*) 是 Long，收窄成 int 供序列化成数字；量级远小于 int 上限，溢出不可能发生 */
    private static int toCount(Long value) {
        return value == null ? 0 : value.intValue();
    }
}
