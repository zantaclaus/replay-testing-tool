import { ToolApi } from './api/toolApi';
import { stack } from './stack/stack';

/** In the end-to-end tests a replay started here has one lane (playwright.config.ts). */
export const tool1 = new ToolApi(stack.tool1);
/** In the end-to-end tests a replay started here has eight lanes. */
export const tool2 = new ToolApi(stack.tool2);
