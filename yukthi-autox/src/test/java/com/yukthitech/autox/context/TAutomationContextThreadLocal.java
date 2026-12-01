/**
 * Copyright (c) 2022 "Yukthi Techsoft Pvt. Ltd." (http://yukthitech.com)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.yukthitech.autox.context;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.io.FileUtils;
import org.testng.Assert;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;

import com.yukthitech.autox.config.ApplicationConfiguration;
import com.yukthitech.utils.exceptions.InvalidStateException;

/**
 * Tests ThreadLocal binding and inherit/clear/wait APIs on {@link AutomationContext}.
 */
public class TAutomationContextThreadLocal
{
	@AfterMethod
	public void cleanupThreadLocal() throws Exception
	{
		AutomationContext ctx = AutomationContext.getInstance();
		
		if(ctx == null)
		{
			return;
		}
		
		try
		{
			ctx.waitForChildContext(5000L);
		}catch(InterruptedException ex)
		{
			Thread.currentThread().interrupt();
		}
		
		try
		{
			ctx.reset();
		}catch(Exception ex)
		{
			// best-effort cleanup between tests
		}
	}
	
	private AutomationContext newContext(String workDir) throws Exception
	{
		ApplicationConfiguration config = new ApplicationConfiguration(new Properties());
		config.setWorkDirectory(workDir);
		return new AutomationContext(config);
	}
	
	@Test
	public void testConstructorBindsCurrentThread() throws Exception
	{
		File work = new File("./work-tl-bind-" + System.nanoTime());
		AutomationContext ctx = newContext(work.getPath());
		
		try
		{
			Assert.assertSame(AutomationContext.getInstance(), ctx);
		}finally
		{
			ctx.reset();
		}
		
		Assert.assertNull(AutomationContext.getInstance());
	}
	
	@Test
	public void testInheritAndClearOnChildThread() throws Exception
	{
		File work = new File("./work-tl-inherit-" + System.nanoTime());
		AutomationContext ctx = newContext(work.getPath());
		
		try
		{
			CountDownLatch done = new CountDownLatch(1);
			AtomicReference<AutomationContext> childSeen = new AtomicReference<>();
			AtomicReference<Throwable> error = new AtomicReference<>();
			
			Thread child = new Thread(() ->
			{
				try
				{
					AutomationContext.inheritContext(ctx);
					try
					{
						childSeen.set(AutomationContext.getInstance());
					}finally
					{
						AutomationContext.clearInheritContext();
					}
					
					Assert.assertNull(AutomationContext.getInstance());
				}catch(Throwable ex)
				{
					error.set(ex);
				}finally
				{
					done.countDown();
				}
			}, "t-autox-inherit");
			
			child.start();
			Assert.assertTrue(done.await(30, TimeUnit.SECONDS));
			
			if(error.get() != null)
			{
				throw new AssertionError("Child failed", error.get());
			}
			
			Assert.assertSame(childSeen.get(), ctx);
			Assert.assertTrue(ctx.waitForChildContext(1000L));
		}finally
		{
			ctx.reset();
		}
	}
	
	@Test
	public void testInheritThrowsWhenThreadAlreadyBound() throws Exception
	{
		File work = new File("./work-tl-double-" + System.nanoTime());
		AutomationContext ctx = newContext(work.getPath());
		
		try
		{
			try
			{
				AutomationContext.inheritContext(ctx);
				Assert.fail("Expected InvalidStateException");
			}catch(InvalidStateException ex)
			{
				Assert.assertTrue(ex.getMessage().contains("already has an AutomationContext"));
			}
		}finally
		{
			ctx.reset();
		}
	}
	
	@Test
	public void testResetFailsWhileChildActive() throws Exception
	{
		File work = new File("./work-tl-reset-" + System.nanoTime());
		AutomationContext ctx = newContext(work.getPath());
		
		CountDownLatch childHolding = new CountDownLatch(1);
		CountDownLatch releaseChild = new CountDownLatch(1);
		CountDownLatch childDone = new CountDownLatch(1);
		AtomicReference<Throwable> childError = new AtomicReference<>();
		
		Thread child = new Thread(() ->
		{
			try
			{
				AutomationContext.inheritContext(ctx);
				childHolding.countDown();
				Assert.assertTrue(releaseChild.await(30, TimeUnit.SECONDS));
				AutomationContext.clearInheritContext();
			}catch(Throwable ex)
			{
				childError.set(ex);
			}finally
			{
				childDone.countDown();
			}
		}, "t-autox-reset-child");
		
		try
		{
			child.start();
			Assert.assertTrue(childHolding.await(30, TimeUnit.SECONDS));
			
			try
			{
				ctx.reset();
				Assert.fail("Expected InvalidStateException while child holds context");
			}catch(InvalidStateException ex)
			{
				Assert.assertTrue(ex.getMessage().contains("child thread"));
			}
		}finally
		{
			releaseChild.countDown();
			Assert.assertTrue(childDone.await(30, TimeUnit.SECONDS));
			
			if(childError.get() != null)
			{
				throw new AssertionError("Child failed", childError.get());
			}
			
			Assert.assertTrue(ctx.waitForChildContext(5000L));
			ctx.reset();
		}
	}
	
	@Test
	public void testWaitForChildContextTimeout() throws Exception
	{
		File work = new File("./work-tl-wait-" + System.nanoTime());
		AutomationContext ctx = newContext(work.getPath());
		
		CountDownLatch childHolding = new CountDownLatch(1);
		CountDownLatch releaseChild = new CountDownLatch(1);
		CountDownLatch childDone = new CountDownLatch(1);
		
		Thread child = new Thread(() ->
		{
			try
			{
				AutomationContext.inheritContext(ctx);
				childHolding.countDown();
				releaseChild.await(30, TimeUnit.SECONDS);
				AutomationContext.clearInheritContext();
			}catch(Exception ex)
			{
				// ignore for this test
			}finally
			{
				childDone.countDown();
			}
		}, "t-autox-wait-child");
		
		try
		{
			child.start();
			Assert.assertTrue(childHolding.await(30, TimeUnit.SECONDS));
			Assert.assertFalse(ctx.waitForChildContext(50L));
		}finally
		{
			releaseChild.countDown();
			Assert.assertTrue(childDone.await(30, TimeUnit.SECONDS));
			Assert.assertTrue(ctx.waitForChildContext(5000L));
			ctx.reset();
		}
	}
	
	@Test
	public void testSessionWorkDirectoryIsolatesAndPreservesBase() throws Exception
	{
		File base = new File("./work-tl-base-" + System.nanoTime());
		FileUtils.forceMkdir(base);
		File marker = new File(base, "keep-me.txt");
		FileUtils.writeStringToFile(marker, "preserve", StandardCharsets.UTF_8);
		
		AutomationContext ctx1 = newContext(base.getPath());
		File session1 = ctx1.getWorkDirectory();
		
		try
		{
			Assert.assertTrue(session1.isDirectory());
			Assert.assertEquals(session1.getParentFile().getCanonicalFile(), base.getCanonicalFile());
			Assert.assertTrue(marker.isFile());
			Assert.assertFalse(session1.getName().equals(marker.getName()));
			
			CountDownLatch done = new CountDownLatch(1);
			AtomicReference<File> session2Ref = new AtomicReference<>();
			AtomicReference<Throwable> error = new AtomicReference<>();
			
			Thread child = new Thread(() ->
			{
				try
				{
					AutomationContext ctx2 = newContext(base.getPath());
					File session2 = ctx2.getWorkDirectory();
					session2Ref.set(session2);
					
					Assert.assertTrue(session2.isDirectory());
					Assert.assertEquals(session2.getParentFile().getCanonicalFile(), base.getCanonicalFile());
					Assert.assertNotEquals(session1.getCanonicalFile(), session2.getCanonicalFile());
					Assert.assertTrue(marker.isFile());
					
					ctx2.reset();
					Assert.assertFalse(session2.exists());
					Assert.assertTrue(marker.isFile());
				}catch(Throwable ex)
				{
					error.set(ex);
				}finally
				{
					done.countDown();
				}
			}, "t-autox-work-dir-2");
			
			child.start();
			Assert.assertTrue(done.await(30, TimeUnit.SECONDS));
			
			if(error.get() != null)
			{
				throw new AssertionError("Child failed", error.get());
			}
			
			Assert.assertNotNull(session2Ref.get());
			Assert.assertTrue(session1.isDirectory());
			Assert.assertTrue(marker.isFile());
		}finally
		{
			ctx1.reset();
			Assert.assertTrue(marker.isFile(), "base marker must survive session reset");
			Assert.assertTrue(base.isDirectory(), "base directory must survive session reset");
			
			if(session1.exists())
			{
				FileUtils.deleteQuietly(session1);
			}
			
			Assert.assertFalse(session1.exists(),
					"session work directory should be deleted on reset: " + session1.getAbsolutePath());
		}
	}
	
	@Test
	public void testReportFolderLockAndClean() throws Exception
	{
		File reportBase = new File("./output/rf-lock-" + System.nanoTime());
		FileUtils.forceMkdir(reportBase);
		File stale = new File(reportBase, "stale-report.html");
		FileUtils.writeStringToFile(stale, "old", StandardCharsets.UTF_8);
		
		AutomationContext ctx1 = newContext("./work-tl-rf-" + System.nanoTime());
		
		try
		{
			ctx1.setReportFolder(reportBase);
			
			Assert.assertSame(ctx1.getReportFolder(), reportBase);
			Assert.assertTrue(new File(reportBase, ".autox-report.lock").isFile());
			Assert.assertFalse(stale.exists(), "non-lock contents should be cleaned after lock");
			
			File kept = new File(reportBase, "generated.txt");
			FileUtils.writeStringToFile(kept, "new", StandardCharsets.UTF_8);
			
			CountDownLatch done = new CountDownLatch(1);
			AtomicReference<Throwable> error = new AtomicReference<>();
			
			Thread child = new Thread(() ->
			{
				try
				{
					AutomationContext ctx2 = newContext("./work-tl-rf2-" + System.nanoTime());
					
					try
					{
						ctx2.setReportFolder(reportBase);
						Assert.fail("Expected InvalidStateException when report folder is locked");
					}catch(InvalidStateException ex)
					{
						Assert.assertTrue(ex.getMessage().contains("already in use"));
					}finally
					{
						ctx2.reset();
					}
				}catch(Throwable ex)
				{
					error.set(ex);
				}finally
				{
					done.countDown();
				}
			}, "t-autox-rf-lock-2");
			
			child.start();
			Assert.assertTrue(done.await(30, TimeUnit.SECONDS));
			
			if(error.get() != null)
			{
				throw new AssertionError("Child failed", error.get());
			}
			
			Assert.assertTrue(kept.isFile(), "report output must remain while first session holds lock");
		}finally
		{
			ctx1.reset();
		}
		
		Assert.assertTrue(keptExists(reportBase, "generated.txt"),
				"report output must remain after unlock/reset");
		
		AutomationContext ctx3 = newContext("./work-tl-rf3-" + System.nanoTime());
		
		try
		{
			ctx3.setReportFolder(reportBase);
			Assert.assertFalse(new File(reportBase, "generated.txt").exists(),
					"after re-acquire, previous contents (except lock) should be cleaned");
			Assert.assertTrue(new File(reportBase, ".autox-report.lock").isFile());
		}finally
		{
			ctx3.reset();
		}
	}
	
	private static boolean keptExists(File reportBase, String name)
	{
		return new File(reportBase, name).isFile();
	}
}
