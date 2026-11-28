package vn.edu.ut.its.repository;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;
import vn.edu.ut.its.entity.SystemConfig;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Repository
public interface SystemConfigRepository extends JpaRepository<SystemConfig, Integer>, JpaSpecificationExecutor<SystemConfig> {

    Optional<SystemConfig> findByConfigKey(String configKey);

    default List<SystemConfig> searchByKeyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return findAll();
        }
        String pattern = "%" + keyword.trim().toLowerCase(Locale.ROOT) + "%";
        Specification<SystemConfig> spec = (root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("configKey")), pattern),
                cb.like(cb.lower(root.get("description")), pattern)
        );
        return findAll(spec);
    }
}
