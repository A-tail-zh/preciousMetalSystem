import {defineConfig} from '@playwright/test'
import base from './playwright.config'
import {assertRegisteredIsolation} from '../tools/isolated-test-environment.mjs'

assertRegisteredIsolation()
if(process.env.TEST_DB_SCHEMA!=='audit_bulk_20261023')throw Error('批量验收需要专用隔离库')
export default defineConfig({...base, testIgnore:[], testMatch:'**/bulk-data-live.spec.ts', workers:1, webServer:undefined})
