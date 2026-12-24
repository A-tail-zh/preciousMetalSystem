package com.ruoyi.metal.catalog;

import java.math.BigDecimal;
import jakarta.validation.constraints.*;
import com.fasterxml.jackson.annotation.JsonFormat;

public record MetalQuoteRule(
    @NotNull @Positive Long metalTypeId,
    @NotNull @DecimalMin("0") @Digits(integer=14,fraction=6) @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal materialPrice,
    @NotNull @DecimalMin("0") @Digits(integer=14,fraction=6) @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal metalPrice,
    @NotNull @DecimalMin("0") @Digits(integer=14,fraction=6) @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal shortagePrice,
    @NotNull @Pattern(regexp="WEIGHT|PIECE") String materialFeeUnit,
    @NotNull @Pattern(regexp="WEIGHT|PIECE") String shortageFeeUnit,
    @NotNull @Min(0) Integer version) {}
