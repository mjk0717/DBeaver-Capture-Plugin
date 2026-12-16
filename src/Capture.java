package capture;

import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.concurrent.*;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.*;
import org.eclipse.swt.graphics.*;
import org.eclipse.swt.layout.*;
import org.eclipse.swt.widgets.*;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.data.*;
import org.jkiss.dbeaver.model.exec.*;
import org.jkiss.dbeaver.model.runtime.*;
import org.jkiss.dbeaver.model.struct.*;
import org.jkiss.dbeaver.ui.controls.lightgrid.LightGrid;
import org.jkiss.dbeaver.ui.controls.resultset.*;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditor;
import org.eclipse.ui.IWorkbenchPartSite;

final class Capture implements IResultSetContainer, DBSDataContainer {
    private final DBCExecutionContext context;
    private final DBPProject project;
    private final Query query;
    private final Shell shell;
    private final CTabFolder tabs;
    private final Composite top;
    private final ResultSetViewer viewer;
    private final int sqlWidth,sqlHeight;
    private final boolean editorDark;
    private boolean resultDark;
    private int renderedHeight;

    static <T> T ui(Display display, Callable<T> action) throws Exception {
        var task=new FutureTask<>(action);
        display.syncExec(task);
        try { return task.get(); }
        catch(ExecutionException e) {
            if(e.getCause() instanceof Exception ex)throw ex;
            throw new IllegalStateException(e.getCause());
        }
    }
    static String export(SQLEditor editor,DBCExecutionContext ctx,Query q,Path dir,int cap,Display display,IProgressMonitor monitor,boolean forceDark) throws Exception {
        Capture view=ui(display,()->new Capture(editor.getSite(),editor.getProject(),editor.getEditorControl(),ctx,q));
        try {
            return view.write(dir,cap,display,monitor,forceDark);
        } finally {display.syncExec(view.shell::dispose);}
    }
    String write(Path dir,int cap,Display display,IProgressMonitor monitor,boolean forceDark) throws Exception {
        int rows=0;
        long start=System.nanoTime();
        String failure=null;
        DBDDataReceiver receiver=viewer.getDataReceiver();
        try(var session=context.openSession(new VoidProgressMonitor(){
                public boolean isCanceled(){return monitor.isCanceled();}
            },DBCExecutionPurpose.USER,"Export SQL screenshot");
            var stmt=session.prepareStatement(DBCStatementType.QUERY,query.sql(),false,false,false)) {
            stmt.setLimit(0,10);
            if(!stmt.executeStatement())throw new DBCException("No result set");
            try(var rs=stmt.openResultSet()) {
                if(rs==null)throw new DBCException("Empty result set");
                receiver.fetchStart(session,rs,0,-1);
                while(rows<10 && !monitor.isCanceled() && rs.nextRow()) {
                    receiver.fetchRow(session,rs);
                    rows++;
                }
                if(monitor.isCanceled())throw new InterruptedException();
                receiver.fetchEnd(session,rs);
            }
        } catch(org.jkiss.dbeaver.DBException e) {
            failure=e.getMessage()==null?e.toString():e.getMessage();
        } finally {receiver.close();}
        if(monitor.isCanceled())throw new InterruptedException();
        String error=failure;
        String status=rows+" row(s) fetched - "+(System.nanoTime()-start)/1000000+" ms";
        var data=ui(display,()->render(cap,status,error));
        if (forceDark || editorDark) {
            int divider = Math.round((float)data.height * sqlHeight / renderedHeight);
            if (!editorDark) DarkTheme.apply(data,0,divider,monitor);
            if (!resultDark) DarkTheme.apply(data,divider,data.height,monitor);
        }
        ImageLoader loader=new ImageLoader();
        loader.data=new ImageData[]{data};
        var buffer=new ByteArrayOutputStream();
        loader.save(buffer,SWT.IMAGE_PNG);
        query.save(dir,buffer.toByteArray(),error!=null);
        return error;
    }

    Capture(IWorkbenchPartSite site,DBPProject project,StyledText source,DBCExecutionContext context,Query query) {
        this.context=context;
        this.project=project;
        this.query=query;
        editorDark=DarkTheme.isDark(source.getBackground());
        shell=new Shell(site.getShell(),SWT.NO_TRIM|SWT.NO_FOCUS|SWT.TOOL);
        shell.setLocation(-30000,-30000);
        try {
            shell.setLayout(null);
            top=new Composite(shell,SWT.NONE);
            var layout=new GridLayout(2,false);
            layout.marginHeight=layout.marginWidth=layout.horizontalSpacing=0;
            top.setLayout(layout);
            StyledText numbers=new StyledText(top,SWT.READ_ONLY|SWT.RIGHT);
            numbers.setFont(source.getFont());
            numbers.setBackground(source.getBackground());
            numbers.setForeground(source.getDisplay().getSystemColor(editorDark ? SWT.COLOR_GRAY : SWT.COLOR_DARK_GRAY));
            numbers.setLineSpacing(source.getLineSpacing());
            numbers.setMargins(8,6,8,6);
            GridData gutter = new GridData(SWT.LEFT,SWT.FILL,false,true);
            numbers.setLayoutData(gutter);
            StyledText sql=new StyledText(top,SWT.READ_ONLY|SWT.MULTI);
            sql.setLayoutData(new GridData(SWT.FILL,SWT.FILL,true,true));
            sql.setFont(source.getFont());
            sql.setLineSpacing(source.getLineSpacing());
            sql.setTabs(source.getTabs());
            sql.setBackground(source.getBackground());
            sql.setForeground(source.getForeground());
            sql.setMargins(8,6,12,6);
            sql.setText(query.display());
            int from=query.offset(),length=query.display().length();
            if(from+length<=source.getCharCount() && source.getTextRange(from,length).equals(query.display())) {
                var ranges=source.getStyleRanges(from,length,true);
                for(var range:ranges)range.start-=from;
                sql.setStyleRanges(ranges);
            }
            StringBuilder lines=new StringBuilder();
            for(int i=1;i<=sql.getLineCount();i++){
                if(i>1) lines.append('\n');
                lines.append(i);
            }
            numbers.setText(lines.toString());
            // StyledText may estimate its preferred width from only the first visible lines.
            GC measure = new GC(numbers);
            try {
                int digitWidth = 0;
                for (int n = 0; n < 10; n++) {
                    digitWidth = Math.max(digitWidth, measure.textExtent(Integer.toString(n)).x);
                }
                gutter.widthHint = numbers.getLeftMargin() + numbers.getRightMargin()
                        + digitWidth * Integer.toString(sql.getLineCount()).length() + 2;
            } finally {
                measure.dispose();
            }
            // Include long lines below the range SWT initially measures, with tabs and styles.
            int maxRight = 0;
            for (int line = 0; line < sql.getLineCount(); line++) {
                int start = sql.getOffsetAtLine(line);
                int lengthOnLine = sql.getLine(line).length();
                if (lengthOnLine == 0) continue;
                Rectangle bounds = sql.getTextBounds(start, start + lengthOnLine - 1);
                maxRight = Math.max(maxRight, bounds.x + bounds.width);
            }
            ((GridData)sql.getLayoutData()).widthHint = maxRight + sql.getRightMargin();
            Point size=top.computeSize(SWT.DEFAULT,SWT.DEFAULT);
            sqlWidth=size.x;
            sqlHeight=size.y;
            tabs=new CTabFolder(shell,SWT.TOP|SWT.BORDER|SWT.CLOSE);
            var tab=new CTabItem(tabs,SWT.CLOSE);
            tab.setText(query.label().replace("&","&&")+" "+query.number());
            viewer=new ResultSetViewer(tabs,site,this);
            tab.setControl(viewer.getControl());
            tabs.setSelection(0);
            resize(1000,460);
        } catch(Throwable e) {shell.dispose();throw e;}
    }
    private void resize(int w,int h) {
        if(w>32000 || h+sqlHeight>32000 || (long)w*(h+sqlHeight)>32_000_000)
            throw new IllegalArgumentException("Image too large: "+w+" x "+(h+sqlHeight));
        shell.setSize(w,sqlHeight+h);
        top.setBounds(0,0,w,sqlHeight);
        tabs.setBounds(0,sqlHeight,w,h);
        shell.layout(true,true);
    }
    static LightGrid grid(Composite root) {
        if(root instanceof LightGrid g)return g;
        for(Control child:root.getChildren())if(child instanceof Composite c && c.getVisible()){
            LightGrid found=grid(c);
            if(found!=null)return found;
        }
        return null;
    }
    private ImageData render(int cap,String status,String error) {
        if(error==null) {
            viewer.setStatus(status);
            LightGrid grid=grid(viewer.getControl());
            if(grid==null)throw new IllegalStateException("Grid presentation unavailable");
            grid.setMaxColumnDefWidth(cap);
            if(grid instanceof org.jkiss.dbeaver.ui.controls.resultset.spreadsheet.Spreadsheet sheet)sheet.packColumns(true);
            resultDark=DarkTheme.isDark(grid.getBackground());
            // The row-header getter is private on 25.x. The first column starts after it.
            int w=(grid.getColumnCount()==0 ? 0 : grid.getColumnBounds(0).x)+4;
            for(int i=0;i<grid.getColumnCount();i++){
                var col=grid.getColumn(i);
                col.setWidth(Math.min(col.getWidth(),cap));
                w+=col.getWidth();
            }
            int h=grid.getHeaderHeight()+Math.max(1,grid.getItemCount())*(grid.getItemHeight()+1)+4;
            for(int i=0;i<3;i++){
                var area=grid.getClientArea();
                resize(Math.max(Math.max(620,sqlWidth),tabs.getSize().x-area.width+w),tabs.getSize().y-area.height+h);
            }
        } else {
            StyledText msg=new StyledText(tabs,SWT.READ_ONLY|SWT.MULTI);
            msg.setFont(top.getChildren()[1].getFont());
            msg.setBackground(top.getChildren()[1].getBackground());
            resultDark=DarkTheme.isDark(msg.getBackground());
            msg.setForeground(resultDark ? new Color(255,142,142) : shell.getDisplay().getSystemColor(SWT.COLOR_DARK_RED));
            msg.setMargins(12,12,12,12);
            msg.setText(error);
            tabs.getItem(0).setControl(msg);
            Point size=msg.computeSize(SWT.DEFAULT,SWT.DEFAULT);
            resize(Math.max(620,Math.max(sqlWidth,size.x+8)),Math.max(110,size.y+tabs.getTabHeight()+12));
        }
        shell.setVisible(true);
        shell.layout(true,true);
        shell.update();
        Point size=shell.getSize();
        renderedHeight=size.y;
        Image image=new Image(shell.getDisplay(),size.x,size.y);
        try {
            GC gc=new GC(image);
            try {
                for(Control part:new Control[]{top,tabs}) {
                    Point partSize=part.getSize();
                    Image section=new Image(shell.getDisplay(),partSize.x,partSize.y);
                    try {
                        GC target=new GC(section);
                        try {
                            if(!part.print(target))throw new IllegalStateException("SWT print failed");
                        } finally {target.dispose();}
                        gc.drawImage(section,0,part==top?0:sqlHeight);
                    } finally {section.dispose();}
                }
            } finally { gc.dispose(); }
            return image.getImageData(shell.getMonitor().getZoom());
        } finally {image.dispose();}
    }
    public String getName(){return query.label();}
    public String getDescription(){return query.sql();}
    public boolean isPersisted(){return false;}
    public DBSObject getParentObject(){return context.getDataSource().getContainer();}
    public DBPDataSource getDataSource(){return context.getDataSource();}
    public DBPProject getProject(){return project;}
    public DBCExecutionContext getExecutionContext(){return context;}
    public DBSDataContainer getDataContainer(){return this;}
    public IResultSetController getResultSetController(){return viewer;}
    public boolean isReadyToRun(){return false;}
    public IResultSetDecorator createResultSetDecorator(){
        return new QueryResultsDecorator() {
            @Override public Boolean getAutoRecordMode() { return false; }
            @Override public long getDecoratorFeatures() {
                return super.getDecoratorFeatures() & ~IResultSetDecorator.FEATURE_PANELS;
            }
        };
    }
    public String[] getSupportedFeatures(){return new String[0];}
    public void openNewContainer(DBRProgressMonitor m,DBSDataContainer c,DBDDataFilter f){throw new UnsupportedOperationException();}
    public long countData(DBCExecutionSource s,DBCSession c,DBDDataFilter f,long flags){return -1;}
    public DBCStatistics readData(DBCExecutionSource s,DBCSession c,DBDDataReceiver r,DBDDataFilter f,long a,long n,long flags,int size){
        throw new UnsupportedOperationException();
    }
}
