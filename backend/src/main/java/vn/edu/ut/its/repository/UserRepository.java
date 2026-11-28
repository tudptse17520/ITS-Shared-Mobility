package vn.edu.ut.its.repository;

import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import vn.edu.ut.its.constant.Role;
import vn.edu.ut.its.constant.UserStatus;
import vn.edu.ut.its.entity.User;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Repository interface for User entity.
 */
@Repository
public interface UserRepository extends JpaRepository<User, Long>, JpaSpecificationExecutor<User> {

    boolean existsByRole(Role role);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select account from User account where account.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    /**
     * Find a user by their username.
     * Useful for authentication logic.
     *
     * @param username the username to search for
     * @return an Optional containing the User if found, or empty
     */
    Optional<User> findByUsername(String username);

    /**
     * Check if a user exists with the given username.
     *
     * @param username the username to check
     * @return true if the user exists
     */
    boolean existsByUsername(String username);

    /**
     * Check if a user exists with the given phone number.
     *
     * @param phoneNumber the phone number to check
     * @return true if the phone number is already registered
     */
    boolean existsByPhoneNumber(String phoneNumber);

    /**
     * Check if another user (excluding the given ID) already uses the specified phone number.
     *
     * @param phoneNumber the phone number to check
     * @param id          the ID of the current user to exclude
     * @return true if the phone number is used by another account
     */
    boolean existsByPhoneNumberAndIdNot(String phoneNumber, Long id);

    /**
     * Search users dynamically by a partial keyword (matching fullName or phoneNumber)
     * and an optional role filter.
     * Both parameters are optional — passing null skips that filter.
     *
     * @param keyword partial text to match against fullName or phoneNumber (case-insensitive)
     * @param role    optional role filter
     * @return list of users matching the criteria
     */
    default List<User> searchUsers(String keyword, Role role, UserStatus status) {
        Specification<User> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (keyword != null && !keyword.isBlank()) {
                String trimmed = keyword.trim();
                String lowerPattern = "%" + trimmed.toLowerCase(Locale.ROOT) + "%";
                String rawPattern = "%" + trimmed + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("username")), lowerPattern),
                        cb.like(cb.lower(root.get("fullName")), lowerPattern),
                        cb.like(root.get("phoneNumber"), rawPattern)
                ));
            }
            if (role != null) {
                predicates.add(cb.equal(root.get("role"), role));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return findAll(spec, Sort.by(Sort.Direction.DESC, "id"));
    }
}
