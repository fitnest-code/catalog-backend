package az.fitnest.catalog.model.entity;

import az.fitnest.catalog.model.entity.Address;
import az.fitnest.catalog.model.entity.BaseAuditableEntity;
import az.fitnest.catalog.model.entity.Category;
import az.fitnest.catalog.model.entity.GymImage;
import az.fitnest.catalog.model.entity.GymSocialLink;
import az.fitnest.catalog.model.entity.GymWorkHour;
import az.fitnest.catalog.model.entity.Review;
import az.fitnest.catalog.model.entity.Trainer;
import az.fitnest.catalog.model.enums.GymStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Entity
@Table(name = "gyms")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = true)
public class Gym
        extends BaseAuditableEntity {
    @Column(name = "name", nullable = false)
    private String name;
    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    // Admin manual overrides for the analytics summary cards. When non-null, the value
    // replaces the figure computed from gym entrance history.
    @Column(name = "analytics_profit_override")
    private Double analyticsProfitOverride;
    @Column(name = "analytics_successful_override")
    private Long analyticsSuccessfulScansOverride;
    @Column(name = "analytics_failed_override")
    private Long analyticsFailedScansOverride;

    @Column(name = "cover_image_url")
    private String coverImageUrl;
    @Column(name = "qr_code_url")
    private String qrCodeUrl;
    @Column(name = "qr_code_value")
    private String qrCodeValue;
    @Column(name = "qr_code_token")
    private String qrCodeToken;
    @Embedded
    private Address address;
    @Column(name = "phone")
    private String phone;
    @Column(name = "email")
    private String email;
    @ElementCollection
    @CollectionTable(name = "gym_social_links", joinColumns = {@JoinColumn(name = "gym_id")})
    @Builder.Default
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    private List<GymSocialLink> socialLinks = new ArrayList<GymSocialLink>();
    @ElementCollection
    @CollectionTable(name = "gym_general_work_hours", joinColumns = {@JoinColumn(name = "gym_id")})
    @Builder.Default
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    @org.hibernate.annotations.BatchSize(size = 20)
    private Set<GymWorkHour> generalWorkHours = new java.util.HashSet<>();

    @ElementCollection
    @CollectionTable(name = "gym_work_hours_woman", joinColumns = {@JoinColumn(name = "gym_id")})
    @Builder.Default
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    @org.hibernate.annotations.BatchSize(size = 20)
    private Set<GymWorkHour> workHoursWoman = new java.util.HashSet<>();

    @ElementCollection
    @CollectionTable(name = "gym_work_hours_man", joinColumns = {@JoinColumn(name = "gym_id")})
    @Builder.Default
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    @org.hibernate.annotations.BatchSize(size = 20)
    private Set<GymWorkHour> workHoursMan = new java.util.HashSet<>();

    @ElementCollection
    @CollectionTable(name = "gym_rest_days", joinColumns = {@JoinColumn(name = "gym_id")})
    @Column(name = "period")
    @Enumerated(EnumType.ORDINAL)
    @Builder.Default
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    @org.hibernate.annotations.BatchSize(size = 20)
    private Set<az.fitnest.catalog.model.enums.GymWorkHourPeriod> restDays = new java.util.HashSet<>();
    @OneToMany(cascade = {CascadeType.ALL}, orphanRemoval = true)
    @JoinColumn(name = "gym_id")
    @Builder.Default
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    private List<GymImage> images = new ArrayList<GymImage>();
    @OneToMany(cascade = {CascadeType.ALL}, orphanRemoval = true)
    @JoinColumn(name = "gym_id")
    @Builder.Default
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    private List<Trainer> trainers = new ArrayList<Trainer>();
    @OneToMany(cascade = {CascadeType.ALL}, orphanRemoval = true)
    @JoinColumn(name = "gym_id")
    @Builder.Default
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    private List<Review> reviews = new ArrayList<Review>();
    @OneToMany(mappedBy = "gym", cascade = {CascadeType.ALL}, orphanRemoval = true)
    @Builder.Default
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    private List<GymDescription> descriptions = new ArrayList<GymDescription>();

    @OneToMany(mappedBy = "gym", cascade = {CascadeType.ALL}, orphanRemoval = true)
    @Builder.Default
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    @org.hibernate.annotations.BatchSize(size = 20)
    private Set<GymSubscription> subscriptions = new HashSet<>();

    @OneToMany(mappedBy = "gym", cascade = {CascadeType.ALL}, orphanRemoval = true)
    @Builder.Default
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    @OrderBy("id")
    private Set<az.fitnest.catalog.model.entity.Room> rooms = new LinkedHashSet<>();

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "gym_main_categories",
        joinColumns = @JoinColumn(name = "gym_id"),
        inverseJoinColumns = @JoinColumn(name = "category_id")
    )
    @Builder.Default
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    private Set<Category> mainCategories = new java.util.HashSet<>();

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "gym_sub_categories",
        joinColumns = @JoinColumn(name = "gym_id"),
        inverseJoinColumns = @JoinColumn(name = "category_id")
    )
    @Builder.Default
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    private Set<Category> subCategories = new java.util.HashSet<>();

    /** One fixed choice: "the first of the set" changed with the way the gym was loaded. */
    private static Category newest(Set<Category> categories) {
        return categories == null ? null : categories.stream()
                .max(java.util.Comparator.comparing(Category::getId,
                        java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder())))
                .orElse(null);
    }

    public Category getCategory() {
        return newest(mainCategories);
    }

    public void setCategory(Category category) {
        if (this.mainCategories == null) {
            this.mainCategories = new java.util.HashSet<>();
        }
        this.mainCategories.clear();
        if (category != null) {
            this.mainCategories.add(category);
        }
    }

    public Category getSubCategory() {
        return newest(subCategories);
    }

    public void setSubCategory(Category subCategory) {
        if (this.subCategories == null) {
            this.subCategories = new java.util.HashSet<>();
        }
        this.subCategories.clear();
        if (subCategory != null) {
            this.subCategories.add(subCategory);
        }
    }

    public Set<Category> getCategories() {
        Set<Category> cats = new java.util.HashSet<>();
        if (mainCategories != null) {
            cats.addAll(mainCategories);
        }
        if (subCategories != null) {
            cats.addAll(subCategories);
        }
        return cats;
    }

    public Set<LessonType> getAvailableLessonTypes() {
        Set<LessonType> lessonTypes = new java.util.LinkedHashSet<>();
        for (Category category : getCategories()) {
            if (category.getLessonTypes() != null) {
                lessonTypes.addAll(category.getLessonTypes());
            }
        }
        return lessonTypes;
    }

    @Column(name = "rating")
    @Builder.Default
    private Double rating = 0.0;
    @Column(name = "reviews_count")
    @Builder.Default
    private Integer reviewsCount = 0;
    @Column(name = "is_new")
    @Builder.Default
    private Boolean isNew = false;
    @Column(name = "has_subcategories")
    @Builder.Default
    private Boolean hasSubcategories = false;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    @Builder.Default
    private GymStatus status = GymStatus.ACTIVE;

    @Column(name = "is_reservation_enabled")
    @Builder.Default
    private Boolean isReservationEnabled = false;

    @Column(name = "creation_step")
    @Builder.Default
    private Integer creationStep = 1;

    /**
     * Master switch for R18: whether this gym can be selected as a home gym.
     * Default is off — admin must enable via membership policy {@code primaryEnabled}
     * (synced into this column). Disabling does not remove existing selections; order
     * expires them at the end of the current subscription month.
     */
    @Column(name = "home_eligible")
    @Builder.Default
    private Boolean homeEligible = false;

    /**
     * Set when the one-time "new gym" push is claimed. Left null until the first
     * activation so a failed send can be retried. Not part of any API response.
     */
    @Column(name = "new_gym_push_sent_at")
    private LocalDateTime newGymPushSentAt;

    public Long getGymId() {
        return getId();
    }

    public String getQrCodeValue() {
        return qrCodeValue;
    }

    public void setQrCodeValue(String qrCodeValue) {
        this.qrCodeValue = qrCodeValue;
    }

    public String getQrCodeToken() {
        return qrCodeToken;
    }

    public void setQrCodeToken(String qrCodeToken) {
        this.qrCodeToken = qrCodeToken;
    }
}
