package capture;
import org.eclipse.ui.*;
import org.eclipse.swt.widgets.*;
import org.eclipse.swt.custom.*;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.connection.*;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.*;
import org.jkiss.dbeaver.registry.*;
import org.jkiss.dbeaver.registry.driver.DriverDescriptor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import java.io.*;
import java.nio.file.Path;

public class Smoke implements IStartup {
    private static String contributionId(MenuItem item) {
        return item.getData() instanceof org.eclipse.jface.action.IContributionItem c ? c.getId() : null;
    }

    private static void checkExportMenu(Menu menu) {
        menu.notifyListeners(org.eclipse.swt.SWT.Show, new Event());
        try {
            boolean found = false;
            for (var item : menu.getItems()) {
                String id = contributionId(item);
                if ("SQL-Screenshot.export".equals(id)) throw new AssertionError("Duplicate top-level export");
                if (!"org.jkiss.dbeaver.ui.editors.sql.SQLEditor.execute".equals(id)) continue;
                Menu execute = item.getMenu();
                execute.notifyListeners(org.eclipse.swt.SWT.Show, new Event());
                try {
                    var items = execute.getItems();
                    for (int i = 1; i < items.length; i++) {
                        if ("SQL-Screenshot.export".equals(contributionId(items[i])) &&
                            "org.jkiss.dbeaver.ui.editors.sql.export.data".equals(contributionId(items[i-1]))) {
                            found = true;
                        }
                    }
                } finally {
                    execute.notifyListeners(org.eclipse.swt.SWT.Hide, new Event());
                }
            }
            if (!found) throw new AssertionError("Expected screenshot export after Export from Query in Execute");
        } finally {
            menu.notifyListeners(org.eclipse.swt.SWT.Hide, new Event());
        }
    }

    public void earlyStartup() {
        String base=System.getProperty("capture.test");
        if(base==null)return;
        try(PrintWriter log=new PrintWriter(new File(base,"out.log"),"UTF-8")){
            try {
                Display d=PlatformUI.getWorkbench().getDisplay();
                var project=DBWorkbench.getPlatform().getWorkspace().getActiveProject();
                log.println(project);log.flush();
                var driver=(DriverDescriptor)DataSourceProviderRegistry.getInstance().getDataSourceProvider("h2").getDriver("h2_embedded");
                log.println(driver);log.flush();
                driver.disabledAllDefaultLibraries();
                driver.addDriverLibrary(new File(base,"h2.jar").getAbsolutePath(),DBPDriverLibrary.FileType.jar);
                var cfg=new DBPConnectionConfiguration();
                cfg.setUrl("jdbc:h2:mem:capture");
                cfg.setUserName("sa");
                var ds=project.getDataSourceRegistry().createDataSource(driver,cfg);
                ds.setName("Smoke");
                ds.setSavePassword(true);
                ds.connect(new VoidProgressMonitor(),false,false);
                var ctx=DBUtils.getDefaultContext(ds.getDataSource(),true);
                String doc="-- 테스트\nSELECT X AS ID, '한글' AS NAME FROM SYSTEM_RANGE(1, 200);\n-- 에러\nSELECT * FROM missing_table;\nSELECT 1 AS ONE WHERE 1=0;\nWITH t AS (SELECT 1 AS ID) SELECT * FROM t;\nDELETE FROM t;";
                final String script=doc+"\nSELECT "+java.util.stream.IntStream.rangeClosed(1,28).mapToObj(n->"X AS FIELD_"+n).collect(java.util.stream.Collectors.joining(",\n"))+" FROM SYSTEM_RANGE(1,11);\nSELECT * FROM INFORMATION_SCHEMA.TABLES;"
                    + "\n-- Long query\nSELECT 1\n" + " + 1\n".repeat(100)
                    + " ".repeat(220) + " AS LAST_LINE;";
                Capture.ui(d,()->{
                    org.jkiss.dbeaver.ui.editors.sql.handlers.SQLEditorHandlerOpenObjectConsole.openAndExecuteSQLScript(PlatformUI.getWorkbench().getActiveWorkbenchWindow(),new org.jkiss.dbeaver.ui.editors.sql.handlers.SQLNavigatorContext(ds,ctx),"Smoke",false,org.eclipse.jface.viewers.StructuredSelection.EMPTY,script);
                    return null;
                });
                Thread.sleep(1200);
                var editor=Capture.ui(d,()->(org.jkiss.dbeaver.ui.editors.sql.SQLEditor)PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage().getActiveEditor());
                var queries=Capture.ui(d,()->{
                    checkExportMenu(editor.getEditorControl().getMenu());
                    var list=new java.util.ArrayList<Query>();
                    String sql=editor.getDocument().get();
                    log.println(sql);
                    int i=0;
                    editor.reloadSyntaxRules();
                    for(var e:editor.extractScriptQueries(0,sql.length(),true,false,true)) {
                        if(e instanceof SQLQuery q) {
                            var task=Query.from(q,++i,sql);
                            log.println(task);
                            if(task!=null)list.add(task);
                        }
                    }
                    log.flush();
                    return list;
                });
                Capture.ui(d,()->{
                    var w=new ExportWizard(editor,ctx,queries,1);
                    var dialog=new org.jkiss.dbeaver.ui.dialogs.MultiPageWizardDialog(editor.getSite().getWorkbenchWindow(),w);
                    dialog.create();
                    try{
                        for(var page:w.getPages()){
                            dialog.showPage(page);
                            log.println(page.getName()+" canFinish "+w.canFinish());
                        }
                        if(!w.canFinish())throw new AssertionError("Finish disabled");
                    } finally {dialog.close();}
                    return null;
                });
                if(queries.size()!=7 || queries.stream().anyMatch(q->q.number()==5))throw new AssertionError("Query filter");
                for(var q:queries){
                    String error=Capture.export(editor,ctx,q,Path.of(base),500,d,new NullProgressMonitor(),true);
                    if((error!=null)!=(q.number()==2))throw new AssertionError(q+" "+error);
                    log.println(error);
                }
                try(var files=java.nio.file.Files.list(Path.of(base))){
                    if(files.filter(p->p.toString().endsWith(".png")).count()!=7)throw new AssertionError("PNG count");
                }
                // Both the editor and grid must be dark, including when DBeaver is light.
                var dark = javax.imageio.ImageIO.read(Path.of(base,"001_테스트.png").toFile());
                for (int y : new int[]{4, dark.getHeight()/2}) {
                    var sample = new java.awt.Color(dark.getRGB(dark.getWidth()-24,y));
                    if (sample.getRed()+sample.getGreen()+sample.getBlue() > 3*128) {
                        throw new AssertionError("Light background in dark capture at y=" + y);
                    }
                }
                var longSql = javax.imageio.ImageIO.read(Path.of(base,"008_Long query.png").toFile());
                if (longSql.getWidth() < 1000 || longSql.getHeight() < 1000) {
                    throw new AssertionError("The long final line or the SQL body was clipped");
                }
                ds.disconnect(new VoidProgressMonitor());
                log.println("DONE");
            } catch(Throwable e){e.printStackTrace(log);}
        } catch(Throwable e){e.printStackTrace();}
    }
}
