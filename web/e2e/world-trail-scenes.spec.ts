import { expect, test } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { checkTrail } from '../src/shared/worldScene';

type Case = { name: string; valid: boolean; error?: string; scene: unknown };
type CaseFile = { tileAsset: string; moovTrailArt: string[]; cases: Case[] };

// Cùng file ca mẫu với `WorldTrailScenesTest` (JUnit) của api: hai bên phải cho cùng kết quả cho từng ca.
const file: CaseFile = JSON.parse(readFileSync(join(__dirname, '../../api/src/test/resources/world-scene-cases/trail-cases.json'), 'utf-8'));

for (const c of file.cases) {
  test(`cảnh đường mòn: ${c.name}`, () => {
    const result = checkTrail(c.scene, { tileAssets: new Set([file.tileAsset]), moovTrailArt: new Set(file.moovTrailArt) });
    expect(result.ok, c.name).toBe(c.valid);
    if (!result.ok && c.error) {
      expect(result.error.toLowerCase()).toContain(c.error.toLowerCase());
    }
  });
}
