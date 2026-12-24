import {sql} from './local-test-client.mjs'
console.log(sql("SELECT version, checksum, description FROM flyway_schema_history WHERE version='74'"))
