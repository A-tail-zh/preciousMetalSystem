-- 1 indicates a shared metal density configured without a pricing rule.
ALTER TABLE metal_type_quote_rule DROP CHECK chk_metal_quote_rule_del_flag,
 ADD CONSTRAINT chk_metal_quote_rule_state CHECK (del_flag IN ('0','1','2'));
