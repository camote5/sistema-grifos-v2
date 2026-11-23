import { describe, expect, it } from 'vitest';
import configuracion from '../vite.config';

describe('proxy de desarrollo', () => {
  it('el asistente va a su servicio (8099) antes que /api (8081), con el mismo canal', () => {
    const proxy = configuracion.server?.proxy as Record<string, { target: string; headers: Record<string, string> }>;
    expect(Object.keys(proxy)).toEqual(['/api/v1/asistente', '/api']);
    expect(proxy['/api/v1/asistente']).toMatchObject({ target: 'http://localhost:8099', headers: { 'X-Grifo-Canal': 'admin' } });
    expect(proxy['/api']).toMatchObject({ target: 'http://localhost:8081', headers: { 'X-Grifo-Canal': 'admin' } });
  });
});
