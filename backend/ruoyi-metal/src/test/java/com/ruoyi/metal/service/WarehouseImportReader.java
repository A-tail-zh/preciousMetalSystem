package com.ruoyi.metal.service;

import com.ruoyi.common.exception.ServiceException;
import java.util.List;

final class WarehouseImportReader {
    private WarehouseImportReader() {}

    static WarehouseImportService.Result read(WarehouseImportService.Inspection inspection) {
        try {
            return new WarehouseImportService.Result(inspection.readRows(), 0, null, null);
        } catch (ServiceException error) {
            int row = inspection.sheetRow();
            String message = inspection.errorMessage(error.getMessage(), java.util.function.IntUnaryOperator.identity());
            return new WarehouseImportService.Result(List.of(), row, message, error.getCode());
        }
    }
}
