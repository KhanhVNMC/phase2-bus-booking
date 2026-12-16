export async function recoveryTests({compose, check, poll, http, ready, token, id, login, sample, report, readOtp, gatewayError}) {
  const sql = query => compose('exec','-T','postgres','psql','-U','busbooking_user',
    '-d','busbooking','-v','ON_ERROR_STOP=1','-Atc',query);
  const startedAt = () => sql('SELECT pg_postmaster_start_time()');
  const account = () => sql('SELECT user_id, email, full_name, phone, role, status, email_verified, ' +
    'created_at FROM users WHERE user_id = ' + id);
  const profile = async () => {
    const user = await http('/api/users/me', 200, {token});
    if (user.id !== id || user.email !== login.email || !user.emailVerified) {
      throw new Error('Account identity or verification changed');
    }
  };
  const requireStopped = service => {
    const stopped = compose('ps','--all','--status','exited','--services').split(/\s+/);
    if (!stopped.includes(service)) throw new Error(service + ' did not stop');
  };
  const timed = async (service, start, probe) => {
    const t = performance.now();
    start();
    let attempts = 0;
    await poll(async () => {
      attempts++;
      await probe();
    }, 30);
    report.recovery.push({service, attempts, ms:Math.round(performance.now() - t)});
  };

  report.recovery = [];
  let original, pgStart;
  await check('Read verified account from PostgreSQL', () => {
    if (!/^\d+$/.test(id)) throw new Error('Invalid Snowflake ID');
    pgStart = startedAt();
    original = account();
    if (!pgStart || !original.startsWith(id + '|' + login.email + '|') ||
        !original.includes('|USER|ACTIVE|t|')) throw new Error('Expected one verified USER');
  });
  await check('Stop database and probe process health', async () => {
    compose('stop', '--timeout', '10', 'postgres');
    requireStopped('postgres');
    // This endpoint is a liveness probe. It does not query the database.
    const health = await http('/api/health', 200);
    if (health.status !== 'UP') throw new Error('Backend process not available');
  });
  await check('Restart PostgreSQL and read profile through nginx', async () => {
    await timed('postgres', () => compose('start','postgres'), async () => {
      if (sql('SELECT 1') !== '1') throw new Error('PostgreSQL unavailable');
      await profile();
    });
  });
  await check('Compare account and migrations after database restart', () => {
    if (pgStart === startedAt()) throw new Error('Postmaster did not restart');
    if (account() !== original) throw new Error('Stored account changed');
    const count = sql('SELECT count(*) FROM flyway_schema_history WHERE success');
    if (Number(count) !== report.migrations) throw new Error('Migration count changed');
  });
  await check('Authenticate again after database restart', async () => {
    const result = await http('/api/auth/login', 200, {body:login});
    if (result.user.id !== id || !result.token) throw new Error('Password login failed');
  });
  await sample('database-recovered');

  await check('Stop backend and observe nginx gateway failure', async () => {
    compose('stop','--timeout','10','backend');
    requireStopped('backend');
    report.gatewayStatus = await gatewayError();
  });
  await check('Start backend and reuse original JWT', async () => {
    await timed('backend', () => compose('start','backend'), async () => {
      const health = await http('/api/health', 200);
      if (health.status !== 'UP') throw new Error('Javalin unavailable');
      await profile();
    });
  });

  await check('Stop Redis and check independent health endpoint', async () => {
    compose('stop','--timeout','10','redis');
    requireStopped('redis');
    await ready();
  });
  await check('Start Redis and verify PONG', async () => {
    await timed('redis', () => compose('start','redis'), () => {
      const reply = compose('exec','-T','redis','redis-cli','ping');
      if (reply !== 'PONG') throw new Error('No Redis PONG');
    });
  });
  const email = 'again-' + login.email;
  const body = {email, password:login.password, phone:'0987654321', fullName:'Test Redis'};
  let expectedId;
  try {
    await check('Register immediately after Redis PONG', async () => {
      const created = await http('/api/auth/register', 201, {body});
      if (created.emailVerified !== false) throw new Error('Expected unverified account');
      expectedId = created.id;
    });
  } catch (err) {
    // Keep the failed check. Only continue diagnostics for this specific server error.
    if (err.status !== 500) throw err;
  }
  await check('Inspect unverified account after Redis PONG', () => {
    if (!/^again-bbcheck-[a-f0-9]{10}@example\.com$/.test(email)) throw new Error('Invalid test email');
    const ids = sql("SELECT user_id FROM users WHERE NOT email_verified AND email = '" + email + "'");
    report.redisProbe = {status:expectedId ? 201 : 500, stored:ids ? ids.split(/\s+/).length : 0};
    if (!/^\d+$/.test(ids) || (expectedId && ids !== expectedId)) throw new Error('Expected one account');
    expectedId = ids;
  });
  if (report.redisProbe.status === 500) {
    await check('Recover unverified account via resend', async () => {
      await http('/api/auth/resend-verification', 202, {body:{email}});
    });
  }
  await check('Complete OTP verification and login after Redis restart', async () => {
    const code = await readOtp(email);
    await http('/api/auth/verify-email', 204, {body:{email,code}});
    const verified = await http('/api/auth/login', 200, {body:{email,password:login.password}});
    if (!verified.user.emailVerified || verified.user.id !== expectedId) {
      throw new Error('New OTP did not verify correct account');
    }
  });
  await sample('all-recovered');
}
